package tools.anta.photos;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("photos")
public record PhotosProperties(Path dataDir, String databaseUrl, boolean openBrowser, Duration jobLease,
                               Set<String> allowedHosts, Path demoPictures) {

    /** A demo shows one folder of sample pictures and refuses every change. */
    public boolean demo() {
        return demoPictures != null;
    }
}
