package tools.anta.photos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.test.context.DynamicPropertyRegistry;

/** Points the app at one temporary data folder for the whole test run, with a real PostgreSQL inside. */
public final class TestDatabase {
    private static final Path DATA;

    static {
        try {
            DATA = Files.createTempDirectory("media-manager-test");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private TestDatabase() {
    }

    public static void use(DynamicPropertyRegistry registry) {
        registry.add("photos.data-dir", DATA::toString);
        registry.add("photos.added-dir", () -> DATA.resolve("added").toString());
        registry.add("photos.open-browser", () -> false);
    }
}
