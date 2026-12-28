package tools.anta.photos.web;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import tools.anta.photos.PhotosProperties;

/** The addresses inside the page, so reloading one of them works. */
@Controller
class Pages {
    private final PhotosProperties properties;

    Pages(PhotosProperties properties) {
        this.properties = properties;
    }

    record Settings(boolean demo) {
    }

    @GetMapping("/api/settings")
    @ResponseBody
    Settings settings() {
        return new Settings(properties.demo());
    }

    /** Who took the demo's sample pictures. */
    @GetMapping("/credits")
    ResponseEntity<Resource> credits() {
        if (!properties.demo()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML)
                .body(new FileSystemResource(properties.demoPictures().resolveSibling("credits.html")));
    }

    @GetMapping("/duplicates")
    String page() {
        return "forward:/index.html";
    }
}
