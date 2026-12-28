package tools.anta.photos;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
class BrowserOpener {
    private final PhotosProperties properties;

    BrowserOpener(PhotosProperties properties) {
        this.properties = properties;
    }

    @EventListener
    void ready(ApplicationReadyEvent event) {
        if (!(event.getApplicationContext() instanceof WebServerApplicationContext web) || web.getWebServer() == null) {
            return;
        }
        String url = "http://localhost:" + web.getWebServer().getPort();
        LoggerFactory.getLogger(getClass()).info("Media Manager is running at {}", url);
        if (!properties.openBrowser()) {
            return;
        }
        // Not java.awt.Desktop: it needs a graphical Java, and then drawing thumbnails fails where there is no screen.
        String system = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        List<String> command = system.startsWith("windows")
                ? List.of("rundll32", "url.dll,FileProtocolHandler", url)
                : List.of(system.contains("mac") ? "open" : "xdg-open", url);
        try {
            new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            LoggerFactory.getLogger(getClass()).info("Could not open a browser. Open the address above yourself.");
        }
    }
}
