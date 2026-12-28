package tools.anta.photos;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;

/** A PostgreSQL that lives in the app's data folder, and starts and stops with the app. */
final class BundledPostgres implements AutoCloseable {
    private final EmbeddedPostgres postgres;
    private final FileChannel lock;

    private BundledPostgres(EmbeddedPostgres postgres, FileChannel lock) {
        this.postgres = postgres;
        this.lock = lock;
    }

    static class AlreadyRunning extends RuntimeException {
        AlreadyRunning(Path home) {
            super("Media Manager is already running with the data folder " + home);
        }
    }

    static BundledPostgres open(Path home) throws IOException {
        Files.createDirectories(home);
        // The system drops this lock however the app ends, so whoever holds it is the only one using the folder.
        FileChannel lock = FileChannel.open(home.resolve("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            if (!lock(lock)) {
                throw new AlreadyRunning(home);
            }
            stopLeftover(home);
            return new BundledPostgres(launch(home), lock);
        } catch (IOException | RuntimeException e) {
            lock.close();
            throw e;
        }
    }

    private static boolean lock(FileChannel channel) throws IOException {
        try {
            FileLock held = channel.tryLock();
            return held != null;
        } catch (OverlappingFileLockException e) {
            return false;
        }
    }

    static EmbeddedPostgres launch(Path home) throws IOException {
        return EmbeddedPostgres.builder()
                .setDataDirectory(home.resolve("database"))
                .setOverrideWorkingDirectory(home.resolve("postgres").toFile())
                .setCleanDataDirectory(false)
                .setRegisterShutdownHook(false) // Spring closes it, after everything that uses it
                // The library's defaults suit throwaway test databases. This one holds the user's tags.
                .setServerConfig("synchronous_commit", "on")
                .setServerConfig("max_connections", "30")
                .setPGStartupWait(Duration.ofSeconds(60))
                .start();
    }

    /** If the app was killed, its PostgreSQL is still running and would keep a new one from starting. */
    private static void stopLeftover(Path home) throws IOException {
        Path database = home.resolve("database");
        Path pidFile = database.resolve("postmaster.pid");
        if (!Files.exists(pidFile)) {
            return;
        }
        Optional<Path> program = ProcessHandle.of(Long.parseLong(Files.readAllLines(pidFile).getFirst().strip()))
                .flatMap(p -> p.info().command()).map(Path::of);
        // After a restart of the computer the number may belong to some other program, which must be left alone.
        if (program.isEmpty() || !program.get().startsWith(home.resolve("postgres").toRealPath())) {
            return;
        }
        LoggerFactory.getLogger(BundledPostgres.class).info("Stopping the database left over from last time");
        List<String> stop = List.of(program.get().resolveSibling("pg_ctl").toString(), "stop", "-w", "-t", "30",
                "-m", "fast", "-D", database.toString());
        try {
            Process process = new ProcessBuilder(stop).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(40, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IOException("The database left over from last time did not stop. Restart the computer and try again.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while stopping the old database", e);
        }
    }

    String url() {
        return postgres.getJdbcUrl("postgres", "postgres");
    }

    @Override
    public void close() throws IOException {
        try (lock) {
            postgres.close();
        }
    }
}
