package tools.anta.photos.library;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

/** What a scan learned about one file. */
record ScannedFile(Path path, String ext, long size, long modifiedNs, Integer width, Integer height, LocalDateTime taken,
                   String dateSource, String camera, String author, String error, List<String> keywords) {
}
