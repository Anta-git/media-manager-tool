package tools.anta.photos.jobs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.anta.photos.AppTest;

class JobQueueTest extends AppTest {
    private static final Duration LEASE = Duration.ofMinutes(1);
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();

    @Autowired
    private JobQueue queue;
    @Autowired
    private JobRunner runner;

    @BeforeEach
    void pauseTheAppsOwnWorker() {
        runner.stop();
    }

    @AfterEach
    void resume() {
        runner.start();
    }

    private void workerDies(long id) {
        db.sql("UPDATE jobs SET lease_until = now() - interval '1 second' WHERE id = ?").param(id).update();
    }

    @Test
    void theSameWorkIsQueuedOnce() {
        long id = queue.add("scan", "/a").id();
        assertEquals(id, queue.add("scan", "/a").id());
        queue.claim(first, LEASE).orElseThrow();
        queue.finish(id, first, "done", "ok");
        assertEquals("done", queue.find(id).orElseThrow().state());
        assertTrue(queue.add("scan", "/a").id() > id);
    }

    @Test
    void workAskedForWhileItRunsIsDoneOnceMore() {
        long id = queue.add("scan", "/a").id();
        queue.claim(first, LEASE).orElseThrow();
        assertEquals(id, queue.add("scan", "/a").id());
        queue.finish(id, first, "done", "ok");
        assertEquals(id, queue.claim(second, LEASE).orElseThrow().id());
        queue.finish(id, second, "done", "ok");
        assertEquals("done", queue.find(id).orElseThrow().state());

        long stopped = queue.add("scan", "/b").id();
        queue.claim(first, LEASE).orElseThrow();
        queue.add("scan", "/b");
        queue.cancel(stopped);
        queue.finish(stopped, first, "cancelled", "Stopped");
        assertEquals("cancelled", queue.find(stopped).orElseThrow().state());
    }

    @Test
    void workersNeverShareAJob() throws Exception {
        for (int i = 0; i < 40; i++) {
            queue.add("scan", "/" + i);
        }
        List<Long> claimed = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<List<Long>>> workers = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                workers.add(pool.submit(() -> {
                    List<Long> mine = new ArrayList<>();
                    UUID me = UUID.randomUUID();
                    for (var job = queue.claim(me, LEASE); job.isPresent(); job = queue.claim(me, LEASE)) {
                        mine.add(job.get().id());
                    }
                    return mine;
                }));
            }
            for (Future<List<Long>> worker : workers) {
                claimed.addAll(worker.get());
            }
        }
        assertEquals(40, claimed.size());
        assertEquals(40, new HashSet<>(claimed).size());
    }

    @Test
    void aDeadWorkersJobIsTakenOverAndTheOldWorkerIsLockedOut() {
        long id = queue.add("scan", "/a").id();
        queue.claim(first, LEASE).orElseThrow();
        assertTrue(queue.claim(second, LEASE).isEmpty());

        workerDies(id);
        assertEquals(id, queue.claim(second, LEASE).orElseThrow().id());

        assertFalse(queue.renew(id, first, LEASE));
        assertThrows(JobContext.Stopped.class, () -> queue.progress(id, first, 1, 2, "late"));
        queue.finish(id, first, "done", "late");
        assertEquals("running", queue.find(id).orElseThrow().state());
    }

    @Test
    void aJobThatKeepsKillingItsWorkerIsGivenUp() {
        long id = queue.add("scan", "/a").id();
        for (int i = 0; i < JobQueue.MAX_ATTEMPTS; i++) {
            queue.claim(first, LEASE).orElseThrow();
            workerDies(id);
        }
        assertTrue(queue.claim(first, LEASE).isEmpty());
        assertEquals("failed", queue.find(id).orElseThrow().state());
    }

    @Test
    void cancelling() {
        long waiting = queue.add("scan", "/a").id();
        queue.cancel(waiting);
        assertEquals("cancelled", queue.find(waiting).orElseThrow().state());

        long running = queue.add("scan", "/b").id();
        queue.claim(first, LEASE).orElseThrow();
        queue.cancel(running);
        assertTrue(assertThrows(JobContext.Stopped.class, () -> queue.progress(running, first, 1, 2, "x")).cancelled);
    }
}
