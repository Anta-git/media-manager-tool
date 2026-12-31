package tools.anta.photos.web;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.anta.photos.jobs.Job;
import tools.anta.photos.jobs.JobQueue;

@RestController
@RequestMapping("/api")
class JobController {
    private final JobQueue queue;

    JobController(JobQueue queue) {
        this.queue = queue;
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
