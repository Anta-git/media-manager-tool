package tools.anta.photos;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class MediaManagerApplication {
    public static void main(String[] args) {
        SpringApplication.run(MediaManagerApplication.class, args);
    }
}
