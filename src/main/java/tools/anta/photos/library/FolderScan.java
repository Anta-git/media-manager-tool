package tools.anta.photos.library;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.anta.photos.PhotosProperties;
import tools.anta.photos.jobs.JobContext;
import tools.anta.photos.jobs.JobHandler;

/**
 * Brings the index in line with a folder. Files that have not changed since they were indexed are skipped, which is also
 * what makes an interrupted scan carry on where it stopped.
 */
@Component
public class FolderScan implements JobHandler {
    public static final String TYPE = "scan";
    private static final int BATCH = 100;
    private static final Set<String> SKIP = Set.of("$recycle.bin", "system volume information", "node_modules", ".git");

    private final PhotoStore store;
    private final TransactionTemplate transaction;
    private final Path dataDir;

    FolderScan(PhotoStore store, TransactionTemplate transaction, PhotosProperties properties) {
        this.store = store;
        this.transaction = transaction;
        this.dataDir = properties.dataDir().toAbsolutePath().normalize();
    }

    private record Found(Path path, String ext, long size, long modifiedNs) {
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String run(JobContext job) throws Exception {
        Path root = Path.of(job.argument());
        if (!Files.isDirectory(root)) {
            throw new IOException("Folder not found: " + root);
        }
        job.progress(0, 0, "Looking for pictures");
        Map<String, PhotoStore.Known> known = new HashMap<>();
        store.inside(root).forEach(k -> known.put(k.path(), k));
        List<Path> closed = new ArrayList<>();
        List<Found> found = walk(root, closed);

        List<Found> todo = new ArrayList<>();
        List<Long> back = new ArrayList<>();
        for (Found f : found) {
            PhotoStore.Known k = known.remove(f.path.toString());
            if (k == null || k.size() != f.size || k.modifiedNs() != f.modifiedNs) {
                todo.add(f);
            } else if (k.missing()) {
                back.add(k.id());
            }
        }
        // What is left was not found. Files in a folder that would not open may well still be there.
        List<Long> gone = known.values().stream().filter(k -> !k.missing())
                .filter(k -> closed.stream().noneMatch(c -> k.path().startsWith(PhotoStore.prefix(c)) || k.path().equals(c.toString())))
                .map(PhotoStore.Known::id).toList();
        int ready = found.size() - todo.size();
        transaction.executeWithoutResult(t -> {
            job.progress(ready, found.size(), "Reading pictures");
            store.setMissing(gone, true);
            store.setMissing(back, false);
        });

        int unreadable = index(todo, ready, found.size(), job);
        return "%,d pictures found, %,d new or changed, %,d removed, %,d unreadable".formatted(
                found.size(), todo.size(), gone.size(), unreadable)
                + (closed.isEmpty() ? "" : ". %,d places could not be opened".formatted(closed.size()));
    }

    /** Reads files in parallel and saves them in batches. Returns how many were unreadable. */
    private int index(List<Found> todo, int ready, int total, JobContext job) throws Exception {
        int unreadable = 0;
        ExecutorService pool = Executors.newFixedThreadPool(Math.clamp(Runtime.getRuntime().availableProcessors(), 2, 8));
        try {
            for (int i = 0; i < todo.size(); i += BATCH) {
                List<Found> batch = todo.subList(i, Math.min(i + BATCH, todo.size()));
                List<Callable<ScannedFile>> reads = batch.stream().map(f -> (Callable<ScannedFile>) () -> read(f)).toList();
                List<ScannedFile> files = new ArrayList<>();
                for (Future<ScannedFile> result : pool.invokeAll(reads)) {
                    files.add(result.get());
                }
                int done = ready + i + batch.size();
                transaction.executeWithoutResult(t -> {
                    // First, so a worker that lost this job saves nothing.
                    job.progress(done, total, "Reading pictures");
                    files.forEach(store::save);
                });
                unreadable += (int) files.stream().filter(f -> f.error() != null).count();
            }
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
        return unreadable;
    }

    private List<Found> walk(Path root, List<Path> closed) throws IOException {
        List<Found> found = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) {
                Path name = dir.getFileName();
                boolean skip = dir.equals(dataDir)
                        || !dir.equals(root) && name != null && SKIP.contains(name.toString().toLowerCase(Locale.ROOT));
                return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                String ext = extension(file.getFileName().toString());
                if (attributes.isRegularFile() && Images.TYPES.containsKey(ext)) {
                    found.add(new Found(file, ext, attributes.size(), attributes.lastModifiedTime().to(TimeUnit.NANOSECONDS)));
                }
                return Thread.currentThread().isInterrupted() ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                closed.add(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) {
                if (e != null) { // the listing broke off partway
                    closed.add(dir);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        if (Thread.currentThread().isInterrupted()) {
            throw new IOException("Interrupted"); // a partial list would look like missing files
        }
        return found;
    }

    /** The endings of file names that the library picks up. */
    public static Set<String> types() {
        return Images.TYPES.keySet();
    }

    public static String extension(String name) {
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private static ScannedFile read(Found f) {
        Images.Details details = null;
        String error = null;
        try {
            details = Images.details(f.path);
        } catch (IOException | RuntimeException e) { // image readers throw many kinds for damaged files
            error = String.valueOf(e.getMessage()).replace("\0", "");
        }
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime taken = details == null ? null : details.taken();
        String source = "photo metadata";
        if (taken == null) {
            Optional<LocalDateTime> named = FilenameDates.find(f.path.getFileName().toString(), Instant.now(), zone);
            taken = named.orElseGet(() -> LocalDateTime.ofInstant(
                    Instant.ofEpochSecond(0, f.modifiedNs), zone));
            source = named.isPresent() ? "file name" : "file modified date";
        }
        return new ScannedFile(f.path, f.ext, f.size, f.modifiedNs, details == null ? null : details.width(),
                details == null ? null : details.height(), taken, source, details == null ? null : details.camera(),
                details == null ? null : details.author(), error,
                details == null ? List.of() : details.keywords());
    }
}
