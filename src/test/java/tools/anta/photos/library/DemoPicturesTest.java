package tools.anta.photos.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class DemoPicturesTest {
    private static final Path PICTURES = Path.of("demo/pictures");

    @Test
    void readsPhotographerAndKeywords() throws IOException {
        Images.Details details = Images.details(PICTURES.resolve("animals/swans.jpg"));
        assertEquals("Iwan Gabovitch", details.author());
        assertTrue(details.keywords().contains("swan"), () -> "Keywords: " + details.keywords());
    }

    /** The license asks for it. */
    @Test
    void everyPictureIsCredited() throws IOException {
        String credits = Files.readString(PICTURES.resolveSibling("credits.html"));
        try (Stream<Path> files = Files.walk(PICTURES)) {
            List<String> missing = files.filter(Files::isRegularFile)
                    .map(file -> PICTURES.relativize(file).toString().replace('\\', '/'))
                    .filter(name -> !name.startsWith("copies/")) // credited as versions of the others
                    .filter(name -> !credits.contains("<td>" + name + "<"))
                    .toList();
            assertEquals(List.of(), missing);
        }
    }
}
