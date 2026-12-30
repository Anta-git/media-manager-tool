package tools.anta.photos;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("photos")
public record PhotosProperties(Path dataDir, Path addedDir, String databaseUrl, boolean openBrowser, Duration jobLease) {
}
