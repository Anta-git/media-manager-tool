package tools.anta.photos.library;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Component;
import tools.anta.photos.PhotosProperties;

/** Makes thumbnails the first time they are asked for, and keeps them. */
@Component
public class Thumbnails {
    private static final int SIZE = 400;
    private final Path folder;
    private final Semaphore slots = new Semaphore(Math.clamp(Runtime.getRuntime().availableProcessors(), 2, 8));

    Thumbnails(PhotosProperties properties) {
        folder = properties.dataDir().toAbsolutePath().resolve("thumbnails");
    }

    public Path of(Photo photo) throws IOException, InterruptedException {
        // The time in the name makes an edited picture get a new thumbnail.
        Path file = folder.resolve("%02x".formatted(photo.id() % 256)).resolve(photo.id() + "-" + photo.modifiedNs() + ".jpg");
        if (!Files.exists(file)) {
            slots.acquire(); // decoding is heavy, and a page asks for a hundred at once
            try {
                if (!Files.exists(file)) {
                    Images.thumbnail(Path.of(photo.path()), file, SIZE);
                }
            } finally {
                slots.release();
            }
        }
        return file;
    }

    public static String mediaType(Photo photo) {
        return Images.TYPES.get(photo.ext());
    }
}
