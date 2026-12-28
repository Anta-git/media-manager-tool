package tools.anta.photos.duplicates;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** The copies that were found, and which of them the user wants to keep. */
@Repository
public class DuplicateStore {
    private static final int PAGE = 30;
    private static final String CANDIDATE = "p.id, p.path, p.ext, p.size, p.modified_ns, p.width, p.height, p.taken";
    /** Groups that still have a file to keep and another one. */
    private static final String LIVE = "SELECT d.group_id FROM current_duplicates d "
            + "GROUP BY d.group_id HAVING count(*) > 1 AND bool_or(d.keep)";

    private final JdbcClient db;

    DuplicateStore(JdbcClient db) {
        this.db = db;
    }

    /** A picture with its byte-for-byte copies, and its copies at other sizes, formats or quality. */
    record Group(Candidate best, List<Candidate> exact, List<Candidate> pictures) {
    }

    enum Kind {
        SHA256("sha256"), SIGNATURE("signature");

        private final String column;

        Kind(String column) {
            this.column = column;
        }
    }

    public record Copy(int groupId, long id, String path, String name, long size, long modifiedNs, Integer width,
                       Integer height, String match, boolean keep) {
    }

    public record Page(long groups, long marked, long bytes, List<List<Copy>> shown) {
    }

    public record Removal(String path, String kept, String error, OffsetDateTime removedAt) {
    }

    private record Print(long photoId, byte[] value) {
    }

    private record Totals(long marked, long bytes) {
    }

    List<Candidate> candidates() {
        return db.sql("SELECT " + CANDIDATE + " FROM photos p WHERE NOT p.missing AND p.error IS NULL AND p.size > 0 ORDER BY p.id")
                .query(Candidate.class).list();
    }

    Map<Long, byte[]> fingerprints(Kind kind) {
        Map<Long, byte[]> all = new HashMap<>();
        db.sql("SELECT f.photo_id, f." + kind.column + " AS value FROM fingerprints f JOIN photos p ON p.id = f.photo_id "
                        + "WHERE f." + kind.column + " IS NOT NULL AND f.size = p.size AND f.modified_ns = p.modified_ns")
                .query(Print.class).list().forEach(p -> all.put(p.photoId, p.value));
        return all;
    }

    void remember(Candidate c, Kind kind, byte[] value) {
        String other = kind == Kind.SHA256 ? "signature" : "sha256";
        // The other fingerprint is dropped if it was made from an earlier version of the file.
        db.sql("INSERT INTO fingerprints AS f (photo_id, size, modified_ns, " + kind.column + ") VALUES (?, ?, ?, ?) "
                        + "ON CONFLICT (photo_id) DO UPDATE SET size = excluded.size, modified_ns = excluded.modified_ns, "
                        + kind.column + " = excluded." + kind.column + ", " + other + " = CASE WHEN f.size = excluded.size "
                        + "AND f.modified_ns = excluded.modified_ns THEN f." + other + " END")
                .params(c.id(), c.size(), c.modifiedNs(), value).update();
    }

    void replace(List<Group> groups) {
        db.sql("DELETE FROM duplicates").update();
        int id = 0;
        for (Group g : groups) {
            id++;
            add(id, g.best(), "best");
            for (Candidate c : g.exact()) {
                add(id, c, "exact");
            }
            for (Candidate c : g.pictures()) {
                add(id, c, "picture");
            }
        }
    }

    private void add(int group, Candidate c, String match) {
        db.sql("INSERT INTO duplicates (photo_id, group_id, size, modified_ns, match, keep) VALUES (?, ?, ?, ?, ?, ?)")
                .params(c.id(), group, c.size(), c.modifiedNs(), match, match.equals("best")).update();
    }

    public Page page(int offset) {
        long groups = db.sql("SELECT count(*) FROM (" + LIVE + ") live").query(Long.class).single();
        Totals totals = db.sql("SELECT count(*) AS marked, coalesce(sum(p.size), 0) AS bytes FROM current_duplicates d "
                + "JOIN photos p ON p.id = d.photo_id WHERE NOT d.keep AND d.group_id IN (" + LIVE + ")")
                .query(Totals.class).single();
        List<Copy> copies = db.sql("SELECT d.group_id, p.id, p.path, p.name, p.size, p.modified_ns, p.width, p.height, d.match, d.keep "
                        + "FROM current_duplicates d JOIN photos p ON p.id = d.photo_id WHERE d.group_id IN ("
                        + LIVE + " ORDER BY d.group_id LIMIT ? OFFSET ?) ORDER BY d.group_id, d.match <> 'best', d.match, p.id")
                .params(PAGE, Math.max(0, offset)).query(Copy.class).list();
        return new Page(groups, totals.marked, totals.bytes, List.copyOf(copies.stream()
                .collect(Collectors.groupingBy(Copy::groupId, LinkedHashMap::new, Collectors.toList())).values()));
    }

    /** Marks a copy to keep or remove. Returns false if that would leave the group with nothing to keep. */
    @Transactional
    public boolean setKeep(long photoId, boolean keep) {
        lockGroup(photoId);
        return db.sql("UPDATE duplicates d SET keep = ?, removing = false WHERE d.photo_id = ? AND (? OR EXISTS (SELECT 1 "
                        + "FROM current_duplicates o WHERE o.group_id = d.group_id AND o.photo_id <> d.photo_id AND o.keep))")
                .params(keep, photoId, keep).update() == 1;
    }

    /** Two clicks at once must not each unmark the other's last file to keep. */
    private void lockGroup(long photoId) {
        db.sql("SELECT photo_id FROM duplicates WHERE group_id = (SELECT group_id FROM duplicates WHERE photo_id = ?) "
                + "ORDER BY photo_id FOR UPDATE").param(photoId).query(Long.class).list();
    }

    /** Confirms the removal of every marked copy, if there are as many as the user was shown. */
    @Transactional
    public boolean confirmRemoval(long expected) {
        db.sql("SELECT photo_id FROM duplicates ORDER BY photo_id FOR UPDATE").query(Long.class).list();
        db.sql("UPDATE duplicates SET removing = false WHERE removing").update();
        long marked = page(0).marked;
        return marked == expected && marked > 0 && db.sql("UPDATE duplicates SET removing = true WHERE photo_id IN "
                + "(SELECT d.photo_id FROM current_duplicates d WHERE NOT d.keep AND d.group_id IN (" + LIVE + "))").update() == expected;
    }

    List<Candidate> confirmed() {
        return db.sql("SELECT " + CANDIDATE + " FROM current_duplicates d JOIN photos p ON p.id = d.photo_id "
                + "WHERE d.removing ORDER BY d.group_id, p.id").query(Candidate.class).list();
    }

    /** False if the user has since decided to keep it. */
    boolean stillConfirmed(long photoId) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM current_duplicates WHERE photo_id = ? AND removing)")
                .param(photoId).query(Boolean.class).single();
    }

    List<Candidate> keptWith(long photoId) {
        return db.sql("SELECT " + CANDIDATE + " FROM current_duplicates d JOIN photos p ON p.id = d.photo_id WHERE d.keep "
                + "AND d.group_id = (SELECT group_id FROM duplicates WHERE photo_id = ?) ORDER BY d.match <> 'best', p.id")
                .param(photoId).query(Candidate.class).list();
    }

    void removed(Candidate c, String kept, String error) {
        if (error == null) {
            db.sql("UPDATE photos SET missing = true WHERE id = ?").param(c.id()).update();
            db.sql("DELETE FROM duplicates WHERE photo_id = ?").param(c.id()).update();
        } else {
            db.sql("UPDATE duplicates SET removing = false WHERE photo_id = ?").param(c.id()).update();
        }
        db.sql("INSERT INTO removals (path, kept, size, error) VALUES (?, ?, ?, ?)").params(c.path(), kept, c.size(), error).update();
    }

    public List<Removal> removals() {
        return db.sql("SELECT path, kept, error, removed_at FROM removals ORDER BY id DESC LIMIT 200").query(Removal.class).list();
    }
}
