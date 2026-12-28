package tools.anta.photos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

class BundledPostgresTest {
    @TempDir(cleanup = CleanupMode.ON_SUCCESS)
    Path home;

    /** Runs in its own process: starts the database, writes to it, and dies without closing anything. */
    static class KilledApp {
        static final int EXIT = 9;

        public static void main(String[] args) throws Exception {
            Path home = Path.of(args[0]);
            String url = BundledPostgres.open(home).url();
            try (Connection c = DriverManager.getConnection(url)) {
                c.createStatement().execute("CREATE TABLE kept AS SELECT 1");
            }
            Files.writeString(home.resolve("url"), url);
            Runtime.getRuntime().halt(EXIT);
        }
    }

    private static int count(String url) throws SQLException {
        try (Connection c = DriverManager.getConnection(url);
             ResultSet r = c.createStatement().executeQuery("SELECT count(*) FROM kept")) {
            r.next();
            return r.getInt(1);
        }
    }

    @Test
    void takesOverFromAKilledApp() throws Exception {
        Process killed = new ProcessBuilder(ProcessHandle.current().info().command().orElseThrow(), "-cp",
                System.getProperty("java.class.path"), KilledApp.class.getName(), home.toString())
                .redirectErrorStream(true).redirectOutput(home.resolve("killed.log").toFile()).start();
        assertEquals(KilledApp.EXIT, killed.waitFor());
        String abandoned = Files.readString(home.resolve("url"));
        assertEquals(1, count(abandoned)); // the database outlived the app

        try (BundledPostgres postgres = BundledPostgres.open(home)) {
            assertEquals(1, count(postgres.url()));
            assertThrows(SQLException.class, () -> count(abandoned));
            assertThrows(BundledPostgres.AlreadyRunning.class, () -> BundledPostgres.open(home));
        }
        try (BundledPostgres postgres = BundledPostgres.open(home)) {
            assertEquals(1, count(postgres.url()));
        }
    }
}
