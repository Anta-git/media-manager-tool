package tools.anta.photos.web;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.anta.photos.library.Photo;
import tools.anta.photos.library.PhotoStore;
import tools.anta.photos.library.Thumbnails;
import tools.anta.photos.search.SearchParser;

@RestController
@RequestMapping("/api")
class PhotoController {
    private final PhotoStore store;
    private final Thumbnails thumbnails;

    PhotoController(PhotoStore store, Thumbnails thumbnails) {
        this.store = store;
        this.thumbnails = thumbnails;
    }

    record Details(Photo photo, List<String> tags) {
    }

    record Favorite(boolean on) {
    }

    record NewTag(String name) {
    }

    @GetMapping("/photos")
    PhotoStore.Page search(@RequestParam(defaultValue = "") String q,
                           @RequestParam(defaultValue = "NEWEST") PhotoStore.Sort sort,
                           @RequestParam(defaultValue = "0") int offset) {
        return store.search(q, sort, offset);
    }

    @GetMapping("/tags")
    List<PhotoStore.TagCount> tags(@RequestParam(defaultValue = "") String q) {
        return store.tagCounts(q);
    }

    @GetMapping("/stats")
    PhotoStore.Stats stats() {
        return store.stats();
    }

    @GetMapping("/photos/{id}")
    Details details(@PathVariable long id) {
        return new Details(photo(id), store.tags(id));
    }

    @PutMapping("/photos/{id}/favorite")
    void favorite(@PathVariable long id, @RequestBody Favorite body) {
        if (!store.setFavorite(id, body.on)) {
            throw notFound();
        }
    }

    @PostMapping("/photos/{id}/tags")
    List<String> addTag(@PathVariable long id, @RequestBody NewTag body) {
        String name = body.name == null ? "" : SearchParser.normalize(body.name.replace("\0", ""));
        if (name.isEmpty() || name.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A tag needs 1 to 100 characters");
        }
        if (!store.addTag(id, name)) {
            throw notFound();
        }
        return store.tags(id);
    }

    @DeleteMapping("/photos/{id}/tags")
    List<String> removeTag(@PathVariable long id, @RequestParam String name) {
        store.removeTag(id, name);
        return store.tags(id);
    }

    @GetMapping("/photos/{id}/thumbnail")
    ResponseEntity<Resource> thumbnail(@PathVariable long id) throws InterruptedException {
        try {
            return file(thumbnails.of(photo(id)), "image/jpeg");
        } catch (IOException | RuntimeException e) {
            throw notFound(); // the picture is damaged or gone, and the page shows a placeholder
        }
    }

    @GetMapping("/photos/{id}/file")
    ResponseEntity<Resource> original(@PathVariable long id) {
        Photo photo = photo(id);
        Path path = Path.of(photo.path());
        if (!Files.isRegularFile(path)) {
            throw notFound();
        }
        return file(path, Thumbnails.mediaType(photo));
    }

    private static ResponseEntity<Resource> file(Path path, String type) {
        FileSystemResource resource = new FileSystemResource(path);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(type))
                .cacheControl(CacheControl.noCache().cachePrivate()).lastModified(path.toFile().lastModified()).body(resource);
    }

    private Photo photo(long id) {
        return store.find(id).orElseThrow(PhotoController::notFound);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "That picture is not in the library");
    }
}
