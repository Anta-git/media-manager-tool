package tools.anta.photos.web;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.anta.photos.jobs.Job;
import tools.anta.photos.jobs.JobQueue;
import tools.anta.photos.library.FolderScan;

@RestController
@RequestMapping("/api")
class JobController {
    private final JobQueue queue;

    JobController(JobQueue queue) {
        this.queue = queue;
    }

    record NewScan(String path) {
    }

    @PostMapping("/scans")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Job scan(@RequestBody NewScan body) {
        try {
            // Windows' "Copy as path" adds quotes
            Path path = Path.of(body.path == null ? "" : body.path.strip().replaceAll("^\"|\"$", ""));
            if (path.isAbsolute() && Files.isDirectory(path)) {
                return queue.add(FolderScan.TYPE, path.normalize().toString());
            }
        } catch (InvalidPathException e) {
            // reported below
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter the full path of a folder on this computer");
    }

    @GetMapping("/jobs")
    List<Job> recent() {
        return queue.recent();
    }

    @PostMapping("/jobs/{id}/cancel")
    void cancel(@PathVariable long id) {
        queue.cancel(id);
    }
}
