package tools.anta.photos.duplicates;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.anta.photos.duplicates.DuplicateStore.Group;
import tools.anta.photos.duplicates.DuplicateStore.Kind;
import tools.anta.photos.duplicates.Signatures.Pair;
import tools.anta.photos.jobs.JobContext;
import tools.anta.photos.jobs.JobHandler;
import tools.anta.photos.library.Images;

/**
 * Finds copies in two steps. Identical files are found by checksum. Other copies are found by a tiny signature, which may
 * suggest too many, followed by a strict comparison of every suggested pair.
 */
@Component
public class DuplicateSearch implements JobHandler {
    public static final String TYPE = "duplicates";
    private static final int BATCH = 64;
    private static final byte[] NOT_COMPARABLE = {};

    private final DuplicateStore store;
    private final TransactionTemplate transaction;

    DuplicateSearch(DuplicateStore store, TransactionTemplate transaction) {
        this.store = store;
        this.transaction = transaction;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String run(JobContext job) throws Exception {
        // Whole pictures are held in memory, so the memory allowed decides how many are open at once.
        int threads = (int) Math.clamp(Runtime.getRuntime().maxMemory() >> 29, 1,
                Math.min(8, Runtime.getRuntime().availableProcessors()));
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Candidate> all = store.candidates();
            Map<Long, List<Candidate>> identical = identical(all, job, pool);
            Set<Long> extra = identical.values().stream().flatMap(List::stream).map(Candidate::id).collect(Collectors.toSet());

            List<Candidate> pictures = all.stream().filter(c -> c.width() != null && !extra.contains(c.id())).toList();
            Map<Long, byte[]> signatures = remember(pictures, Kind.SIGNATURE, "Looking at pictures", job, pool);
            job.progress(0, 0, "Looking for possible matches");
            List<Pair> pairs = Signatures.pairs(pictures.stream()
                    .filter(c -> signatures.getOrDefault(c.id(), NOT_COMPARABLE).length > 0)
                    .map(c -> new Signatures.Entry(c, signatures.get(c.id()))).toList());

            List<Group> groups = compare(pairs, job, pool);
            groups = addIdentical(groups, identical, all);
            List<Group> found = groups;
            transaction.executeWithoutResult(t -> {
                job.progress(pairs.size(), pairs.size(), "Saving");
                store.replace(found);
            });
            int copies = groups.stream().mapToInt(g -> g.exact().size() + g.pictures().size()).sum();
            return groups.isEmpty() ? "No duplicates found"
                    : "Pictures with copies: %,d. Extra files: %,d.".formatted(groups.size(), copies);
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    /** Byte-for-byte copies, listed under the ID of the one to keep. */
    private Map<Long, List<Candidate>> identical(List<Candidate> all, JobContext job, ExecutorService pool) throws Exception {
        // Files of different sizes can't be identical, so most never need reading.
        List<Candidate> sameSize = all.stream().collect(Collectors.groupingBy(Candidate::size)).values().stream()
                .filter(g -> g.size() > 1).flatMap(List::stream).toList();
        Map<Long, byte[]> sums = remember(sameSize, Kind.SHA256, "Checking for identical files", job, pool);
        Map<Long, List<Candidate>> found = new HashMap<>();
        sameSize.stream().filter(c -> sums.containsKey(c.id()))
                .collect(Collectors.groupingBy(c -> HexFormat.of().formatHex(sums.get(c.id())))).values().stream()
                .filter(g -> g.size() > 1).forEach(g -> {
                    List<Candidate> sorted = g.stream().sorted(Candidate.BEST_FIRST).toList();
                    found.put(sorted.getFirst().id(), sorted.subList(1, sorted.size()));
                });
        return found;
    }

    /** Works out a fingerprint for each file, saving as it goes, so a restarted search does not repeat them. */
    private Map<Long, byte[]> remember(List<Candidate> photos, Kind kind, String message, JobContext job, ExecutorService pool)
            throws Exception {
        Map<Long, byte[]> known = store.fingerprints(kind);
        List<Candidate> todo = photos.stream().filter(c -> !known.containsKey(c.id())).toList();
        for (int i = 0; i < todo.size(); i += BATCH) {
            List<Candidate> batch = todo.subList(i, Math.min(todo.size(), i + BATCH));
            List<byte[]> prints = all(pool, batch.stream().map(c -> (Callable<byte[]>) () -> fingerprint(c, kind)).toList());
            int done = i + batch.size();
            transaction.executeWithoutResult(t -> {
                job.progress(done, todo.size(), message);
                for (int j = 0; j < batch.size(); j++) {
                    if (prints.get(j) != null) {
                        store.remember(batch.get(j), kind, prints.get(j));
                        known.put(batch.get(j).id(), prints.get(j));
                    }
                }
            });
        }
        return known;
    }

    private static byte[] fingerprint(Candidate c, Kind kind) {
        try {
            byte[] print = !c.unchanged() ? null : kind == Kind.SHA256 ? sha256(c) : PictureMatcher.signature(c.file());
            return c.unchanged() ? print : null; // it may have been saved again while being read
        } catch (Images.NotComparable e) {
            return NOT_COMPARABLE;
        } catch (IOException | RuntimeException e) {
            return null; // unreadable files are never called duplicates
        }
    }

    private static byte[] sha256(Candidate c) throws IOException {
        try (InputStream in = Files.newInputStream(c.file())) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            new DigestInputStream(in, digest).transferTo(OutputStream.nullOutputStream());
            return digest.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<Group> compare(List<Pair> pairs, JobContext job, ExecutorService pool) throws Exception {
        Set<Pair> same = new HashSet<>();
        for (int i = 0; i < pairs.size(); i += BATCH) {
            List<Pair> batch = pairs.subList(i, Math.min(pairs.size(), i + BATCH));
            job.progress(i, pairs.size(), "Comparing pictures in detail");
            List<Boolean> results = all(pool, batch.stream().map(p -> (Callable<Boolean>) () -> same(p)).toList());
            for (int j = 0; j < batch.size(); j++) {
                if (results.get(j)) {
                    same.add(batch.get(j));
                    same.add(new Pair(batch.get(j).b(), batch.get(j).a()));
                }
            }
        }
        return group(same);
    }

    private static boolean same(Pair pair) {
        try {
            return PictureMatcher.same(pair.a().file(), pair.b().file()) && pair.a().unchanged() && pair.b().unchanged();
        } catch (IOException | RuntimeException e) {
            LoggerFactory.getLogger(DuplicateSearch.class).warn("Could not compare {} with {}", pair.a().path(), pair.b().path(), e);
            return false;
        }
    }

    /**
     * Groups copies so that every one was compared with the picture being kept. If A matches B and B matches C, that does
     * not make A match C: small differences could add up along a chain.
     */
    static List<Group> group(Set<Pair> same) {
        List<Candidate> left = same.stream().map(Pair::a).distinct().sorted(Candidate.BEST_FIRST)
                .collect(Collectors.toCollection(ArrayList::new));
        List<Group> groups = new ArrayList<>();
        while (!left.isEmpty()) {
            Candidate best = left.removeFirst();
            List<Candidate> copies = left.stream().filter(c -> same.contains(new Pair(best, c))).toList();
            if (!copies.isEmpty()) {
                groups.add(new Group(best, List.of(), copies));
                left.removeAll(copies);
            }
        }
        return groups;
    }

    /** Joins the two kinds: an identical file belongs wherever its twin went. */
    private static List<Group> addIdentical(List<Group> groups, Map<Long, List<Candidate>> identical, List<Candidate> all) {
        Map<Long, List<Candidate>> left = new TreeMap<>(identical);
        List<Group> out = new ArrayList<>();
        for (Group g : groups) {
            List<Candidate> pictures = new ArrayList<>();
            for (Candidate c : g.pictures()) {
                pictures.add(c);
                pictures.addAll(left.getOrDefault(c.id(), List.of()));
                left.remove(c.id());
            }
            List<Candidate> exact = left.remove(g.best().id());
            out.add(new Group(g.best(), exact == null ? List.of() : exact, pictures));
        }
        Map<Long, Candidate> byId = all.stream().collect(Collectors.toMap(Candidate::id, c -> c));
        left.forEach((id, copies) -> out.add(new Group(byId.get(id), copies, List.of())));
        return out;
    }

    private static <T> List<T> all(ExecutorService pool, List<Callable<T>> work) throws Exception {
        List<T> results = new ArrayList<>();
        try {
            for (Future<T> result : pool.invokeAll(work)) {
                results.add(result.get());
            }
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        }
        return results;
    }
}
