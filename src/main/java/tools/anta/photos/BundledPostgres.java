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
import org.slf4j.Logger;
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
        Logger log = LoggerFactory.getLogger(BundledPostgres.class);
        long pid = Long.parseLong(Files.readAllLines(pidFile).getFirst().strip());
        Optional<ProcessHandle> process = ProcessHandle.of(pid);
        if (process.isEmpty()) {
            return; // it ended too, and PostgreSQL clears up after itself
        }
        // After a restart of the computer the number may belong to some other program, which must be left alone.
        Optional<Path> program = process.get().info().command().map(Path::of).filter(Files::exists);
        // Real paths, because Windows can give the same folder a short name, such as RUNNER~1.
        if (program.isEmpty() || !program.get().toRealPath().startsWith(home.resolve("postgres").toRealPath())) {
            log.info("Process {} is not our database but {}", pid, program.map(Path::toString).orElse("unknown"));
            return;
        }
        log.info("Stopping the database left over from last time");
        List<String> stop = List.of(program.get().resolveSibling("pg_ctl").toString(), "stop", "-w", "-t", "30",
                "-m", "fast", "-D", database.toString());
        try {
            Process stopping = new ProcessBuilder(stop).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!stopping.waitFor(40, TimeUnit.SECONDS) || stopping.exitValue() != 0) {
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
