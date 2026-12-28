package tools.anta.photos.jobs;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import tools.anta.photos.PhotosProperties;

/** Runs queued jobs one at a time on a background thread. */
@Component
class JobRunner implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(JobRunner.class);
    private static final Duration IDLE = Duration.ofMillis(500);

    private final JobQueue queue;
    private final Map<String, JobHandler> handlers;
    private final Duration lease;
    private final UUID worker = UUID.randomUUID();
    private volatile boolean running;
    private Thread thread;

    JobRunner(JobQueue queue, List<JobHandler> handlers, PhotosProperties properties) {
        this.queue = queue;
        this.handlers = handlers.stream().collect(Collectors.toMap(JobHandler::type, Function.identity()));
        this.lease = properties.jobLease();
    }

    @Override
    public void start() {
        running = true;
        thread = Thread.ofPlatform().name("jobs").start(this::loop);
    }

    @Override
    public void stop() {
        running = false;
        thread.interrupt();
        try {
            thread.join(TimeUnit.SECONDS.toMillis(20));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void loop() {
        while (running) {
            try {
                Job job = queue.claim(worker, lease).orElse(null);
                if (job != null) {
                    run(job);
                } else {
                    Thread.sleep(IDLE);
                }
            } catch (InterruptedException e) {
                // stop() was called, and the loop condition ends the thread
            } catch (RuntimeException e) {
                log.error("The job queue is not reachable, trying again", e);
                pause();
            }
        }
    }

    private void run(Job job) {
        Thread heartbeat = Thread.ofVirtual().start(() -> keepLease(job.id()));
        try {
            JobHandler handler = handlers.get(job.type());
            if (handler == null) {
                throw new IllegalStateException("Nothing handles jobs of type " + job.type());
            }
            queue.finish(job.id(), worker, "done", handler.run(new Context(job)));
        } catch (JobContext.Stopped e) {
            if (e.cancelled) {
                queue.finish(job.id(), worker, "cancelled", "Stopped. Finished work was kept.");
            } else {
                log.warn("Job {} was taken over by another worker", job.id());
            }
        } catch (Exception e) {
            boolean stopping = !running;
            Thread.interrupted(); // the connection pool refuses interrupted threads
            if (stopping) {
                queue.release(job.id(), worker);
            } else {
                log.error("Job {} failed", job.id(), e);
                queue.finish(job.id(), worker, "failed", e.getMessage() == null ? e.toString() : e.getMessage());
            }
        } finally {
            heartbeat.interrupt();
        }
    }

    private void keepLease(long id) {
        try {
            while (true) {
                Thread.sleep(lease.dividedBy(3));
                try {
                    if (!queue.renew(id, worker, lease)) {
                        return;
                    }
                } catch (RuntimeException e) {
                    log.warn("Could not renew the lease on job {}", id, e);
                }
            }
        } catch (InterruptedException e) {
            // the job ended
        }
    }

    private void pause() {
        try {
            Thread.sleep(2000);
        } catch (InterruptedException e) {
            // stop() was called
        }
    }

    private class Context implements JobContext {
        private final Job job;

        Context(Job job) {
            this.job = job;
        }

        @Override
        public String argument() {
            return job.argument();
        }

        @Override
        public void progress(int done, int total, String message) {
            queue.progress(job.id(), worker, done, total, message);
        }
    }
}
