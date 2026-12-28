package tools.anta.photos.trash;

import java.io.IOException;
import java.nio.file.Path;

/** Where removed files go. */
public interface Trash {
    /** Moves a file to the Recycle Bin, or throws and leaves it where it is. Never deletes for good. */
    void accept(Path file) throws IOException;
}
