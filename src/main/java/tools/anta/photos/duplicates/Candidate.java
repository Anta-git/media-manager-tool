package tools.anta.photos.duplicates;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** A file that may have copies. */
record Candidate(long id, String path, String ext, long size, long modifiedNs, Integer width, Integer height,
                 LocalDateTime taken) {
    private static final Set<String> LOSSLESS = Set.of("png", "bmp", "tif", "tiff");

    /** The copy most worth keeping comes first. */
    static final Comparator<Candidate> BEST_FIRST = Comparator.comparingLong(Candidate::pixels).reversed()
            .thenComparing(c -> !LOSSLESS.contains(c.ext))
            .thenComparing(Comparator.comparingLong(Candidate::size).reversed())
            .thenComparing(Candidate::taken)
            .thenComparing(c -> c.path.length())
            .thenComparing(Candidate::id);

    private long pixels() {
        return width == null || height == null ? 0 : (long) width * height;
    }

    Path file() {
        return Path.of(path);
    }

    /** True if the file is still exactly as it was indexed. */
    boolean unchanged() {
        try {
            BasicFileAttributes now = Files.readAttributes(file(), BasicFileAttributes.class);
            return now.size() == size && now.lastModifiedTime().to(TimeUnit.NANOSECONDS) == modifiedNs;
        } catch (IOException e) {
            return false;
        }
    }
}
