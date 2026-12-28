package tools.anta.photos.library;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.anta.photos.search.SearchParser;
import tools.anta.photos.search.SqlFilter;

/** Reads and changes the library's index. */
@Repository
public class PhotoStore {
    public static final int PAGE = 120;
    private static final String COLUMNS = "p.id, p.path, p.name, p.ext, p.size, p.modified_ns, p.width, p.height, p.taken, "
            + "p.date_source, p.camera, p.author, p.error, p.favorite";

    private final JdbcClient db;

    PhotoStore(JdbcClient db) {
        this.db = db;
    }

    public record Page(long total, List<Photo> photos) {
    }

    public record TagCount(String name, long count) {
    }

    public record Stats(long photos, long bytes, long unreadable) {
    }

    public enum Sort {
        NEWEST("p.taken DESC, p.id"), OLDEST("p.taken, p.id"), LARGEST("p.size DESC, p.id"), NAME("lower(p.name), p.id");

        private final String sql;

        Sort(String sql) {
            this.sql = sql;
        }
    }

    public Page search(String text, Sort sort, int offset) {
        SqlFilter filter = SqlFilter.of(SearchParser.parse(text));
        String from = " FROM photos p WHERE NOT p.missing AND " + filter.sql();
        long total = db.sql("SELECT count(*)" + from).params(filter.params()).query(Long.class).single();
        List<Object> params = new ArrayList<>(filter.params());
        params.add(PAGE);
        params.add(Math.max(0, offset));
        return new Page(total, db.sql("SELECT " + COLUMNS + from + " ORDER BY " + sort.sql + " LIMIT ? OFFSET ?")
                .params(params).query(Photo.class).list());
    }

    public Optional<Photo> find(long id) {
        return db.sql("SELECT " + COLUMNS + " FROM photos p WHERE p.id = ? AND NOT p.missing")
                .param(id).query(Photo.class).optional();
    }

    public Stats stats() {
        return db.sql("SELECT count(*) AS photos, coalesce(sum(size), 0) AS bytes, count(error) AS unreadable "
                + "FROM photos WHERE NOT missing").query(Stats.class).single();
    }

    /** The commonest tags among the photos a search finds. */
    public List<TagCount> tagCounts(String text) {
        SqlFilter filter = SqlFilter.of(SearchParser.parse(text));
        return db.sql("SELECT t.name, count(*) AS count FROM photos p JOIN photo_tags pt ON pt.photo_id = p.id "
                        + "JOIN tags t ON t.id = pt.tag_id WHERE NOT p.missing AND " + filter.sql()
                        + " GROUP BY t.name ORDER BY count(*) DESC, t.name LIMIT 60")
                .params(filter.params()).query(TagCount.class).list();
    }

    public List<String> tags(long id) {
        return db.sql("SELECT t.name FROM tags t JOIN photo_tags pt ON pt.tag_id = t.id WHERE pt.photo_id = ? ORDER BY t.name")
                .param(id).query(String.class).list();
    }

    public boolean setFavorite(long id, boolean on) {
        return db.sql("UPDATE photos SET favorite = ? WHERE id = ? AND NOT missing").params(on, id).update() == 1;
    }

    @Transactional
    public boolean addTag(long id, String name) {
        if (find(id).isEmpty()) {
            return false;
        }
        link(id, List.of(name), "user");
        return true;
    }

    public void removeTag(long id, String name) {
        db.sql("DELETE FROM photo_tags WHERE photo_id = ? AND tag_id = (SELECT id FROM tags WHERE name = ?)")
                .params(id, SearchParser.normalize(name)).update();
    }

    record Known(long id, String path, long size, long modifiedNs, boolean missing) {
    }

    /** Every indexed file inside a folder, at any depth. */
    List<Known> inside(Path folder) {
        return db.sql("SELECT id, path, size, modified_ns, missing FROM photos WHERE starts_with(path, ?)")
                .param(prefix(folder)).query(Known.class).list();
    }

    static String prefix(Path folder) {
        String separator = folder.getFileSystem().getSeparator();
        return folder.toString().endsWith(separator) ? folder.toString() : folder + separator;
    }

    void setMissing(Collection<Long> ids, boolean missing) {
        if (!ids.isEmpty()) {
            db.sql("UPDATE photos SET missing = :missing WHERE id = ANY(:ids)")
                    .params(Map.of("missing", missing, "ids", ids.toArray(Long[]::new))).update();
        }
    }

    /** Adds a file, or updates it while keeping its favorite mark and the user's tags. */
    void save(ScannedFile f) {
        long id = db.sql("INSERT INTO photos (path, folder, name, ext, size, modified_ns, width, height, taken, date_source, "
                        + "camera, author, error) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (path) DO UPDATE SET "
                        + "size = excluded.size, modified_ns = excluded.modified_ns, width = excluded.width, "
                        + "height = excluded.height, taken = excluded.taken, date_source = excluded.date_source, "
                        + "camera = excluded.camera, author = excluded.author, error = excluded.error, missing = false RETURNING id")
                .params(f.path().toString(), f.path().getParent().toString(), f.path().getFileName().toString(), f.ext(),
                        f.size(), f.modifiedNs(), f.width(), f.height(), f.taken(), f.dateSource(), f.camera(), f.author(), f.error())
                .query(Long.class).single();
        db.sql("DELETE FROM photo_tags WHERE photo_id = ? AND source = 'file'").param(id).update();
        link(id, f.keywords(), "file");
    }

    private void link(long id, List<String> names, String source) {
        // Sorted, so two transactions adding the same tags take their locks in the same order.
        for (String name : new TreeSet<>(names.stream().map(SearchParser::normalize).filter(n -> !n.isEmpty()).toList())) {
            db.sql("INSERT INTO tags (name) VALUES (?) ON CONFLICT DO NOTHING").param(name).update();
            db.sql("INSERT INTO photo_tags (photo_id, tag_id, source) SELECT ?, id, ? FROM tags WHERE name = ? "
                    + "ON CONFLICT DO NOTHING").params(id, source, name).update();
        }
    }
}
