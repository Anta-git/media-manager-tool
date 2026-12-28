package tools.anta.photos.web;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.anta.photos.duplicates.DuplicateRemoval;
import tools.anta.photos.duplicates.DuplicateSearch;
import tools.anta.photos.duplicates.DuplicateStore;
import tools.anta.photos.jobs.Job;
import tools.anta.photos.jobs.JobQueue;

@RestController
@RequestMapping("/api/duplicates")
class DuplicateController {
    private final DuplicateStore store;
    private final JobQueue queue;

    DuplicateController(DuplicateStore store, JobQueue queue) {
        this.store = store;
        this.queue = queue;
    }

    record Keep(boolean keep) {
    }

    record Removal(long count) {
    }

    @GetMapping
    DuplicateStore.Page page(@RequestParam(defaultValue = "0") int offset) {
        return store.page(offset);
    }

    @PostMapping("/search")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Job search() {
        return queue.add(DuplicateSearch.TYPE, "");
    }

    @PutMapping("/{photoId}")
    void keep(@PathVariable long photoId, @RequestBody Keep body) {
        if (!store.setKeep(photoId, body.keep)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "At least one copy has to stay. Mark another one to keep first.");
        }
    }

    /** The count is what the user saw when confirming, so nothing they did not see is removed. */
    @PostMapping("/removal")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Job remove(@RequestBody Removal body) {
        if (!store.confirmRemoval(body.count)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The selection changed. Check it and try again.");
        }
        return queue.add(DuplicateRemoval.TYPE, "");
    }

    @GetMapping("/removals")
    List<DuplicateStore.Removal> removals() {
        return store.removals();
    }
}
