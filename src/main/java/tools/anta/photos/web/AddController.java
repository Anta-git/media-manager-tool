package tools.anta.photos.web;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.anta.photos.add.AddedPictures;
import tools.anta.photos.add.FolderPicker;
import tools.anta.photos.jobs.Job;
import tools.anta.photos.jobs.JobQueue;
import tools.anta.photos.library.FolderScan;

/** The ways to bring pictures into the library. */
@RestController
@RequestMapping("/api")
class AddController {
    private final JobQueue queue;
    private final FolderPicker picker;
    private final AddedPictures added;
    private final AtomicBoolean picking = new AtomicBoolean();

    AddController(JobQueue queue, FolderPicker picker, AddedPictures added) {
        this.queue = queue;
        this.picker = picker;
        this.added = added;
    }

    record Folder(String path) {
    }

    @PostMapping("/scans")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Job scan(@RequestBody Folder body) {
        try {
            // Windows' "Copy as path" adds quotes
            Path path = Path.of(body.path == null ? "" : body.path.strip().replaceAll("^\"|\"$", ""));
            if (path.isAbsolute() && Files.isDirectory(path)) {
                return add(path);
            }
        } catch (InvalidPathException e) {
            // reported below
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter the full path of a folder on this computer");
    }

    /** Opens the system's folder window and answers once the user is done with it. */
    @PostMapping("/scans/pick")
    List<Job> pick() throws InterruptedException {
        if (!picking.compareAndSet(false, true)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The window for selecting folders is already open");
        }
        try {
            return picker.pick().stream().map(this::add).toList();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED, "The window for selecting folders did not open", e);
        } finally {
            picking.set(false);
        }
    }

    record Added(String path, Set<String> types) {
    }

    /** Where dropped pictures are copied, and which kinds can be. */
    @GetMapping("/added")
    Added added() {
        return new Added(added.folder().toString(), FolderScan.types());
    }

    /** Takes one dropped picture. The page asks for a scan after the last one. */
    @PutMapping("/added")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void save(@RequestParam String name, @RequestParam long modified, HttpServletRequest request) throws IOException {
        try {
            added.save(name, modified, request.getInputStream());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, e.getMessage(), e);
        }
    }

    private Job add(Path folder) {
        return queue.add(FolderScan.TYPE, folder.normalize().toString());
    }
}
