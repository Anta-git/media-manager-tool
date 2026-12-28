package tools.anta.photos.library;

import java.time.LocalDateTime;

public record Photo(long id, String path, String name, String ext, long size, long modifiedNs, Integer width,
                    Integer height, LocalDateTime taken, String dateSource, String camera, String author, String error,
                    boolean favorite) {
}
