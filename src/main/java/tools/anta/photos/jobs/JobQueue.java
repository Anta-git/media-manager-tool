package tools.anta.photos.jobs;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * A job queue in PostgreSQL. A worker holds a job through a lease that it keeps renewing. If the worker dies, the lease
 * runs out and the job can be claimed again.
 */
@Repository
public class JobQueue {
    static final int MAX_ATTEMPTS = 5;
    private static final String COLUMNS =
            "id, type, argument, state, message, done, total, attempts, created_at, finished_at";

    private final JdbcClient db;

    JobQueue(JdbcClient db) {
        this.db = db;
    }

    /** Adds a job, or returns the unfinished one that does the same thing. If that is already running, it runs again after. */
    @Transactional
    public Job add(String type, String argument) {
        return db.sql("INSERT INTO jobs (type, argument) VALUES (?, ?) "
                        + "ON CONFLICT (type, argument) WHERE state IN ('queued', 'running') "
                        + "DO UPDATE SET again = jobs.state = 'running' RETURNING " + COLUMNS)
                .params(type, argument).query(Job.class).single();
    }

    /** Takes the oldest job that is waiting or whose worker went silent. */
    @Transactional
    public Optional<Job> claim(UUID worker, Duration lease) {
        db.sql("UPDATE jobs SET state = 'failed', finished_at = now(), message = 'Gave up after ' || attempts || ' tries' "
                + "WHERE state = 'running' AND lease_until < now() AND attempts >= ?").param(MAX_ATTEMPTS).update();
        // SKIP LOCKED lets several workers claim at once without waiting for, or taking, each other's job.
        return db.sql("UPDATE jobs SET state = 'running', worker = ?, attempts = attempts + 1, again = false, "
                        + "lease_until = now() + ? * interval '1 millisecond' "
                        + "WHERE id = (SELECT id FROM jobs WHERE state = 'queued' OR (state = 'running' AND lease_until < now()) "
                        + "ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED) RETURNING " + COLUMNS)
                .params(worker, lease.toMillis()).query(Job.class).optional();
    }

    /** Extends the lease. Returns false if this worker no longer holds the job. */
    public boolean renew(long id, UUID worker, Duration lease) {
        return db.sql("UPDATE jobs SET lease_until = now() + ? * interval '1 millisecond' "
                        + "WHERE id = ? AND worker = ? AND state = 'running'")
                .params(lease.toMillis(), id, worker).update() == 1;
    }

    public void progress(long id, UUID worker, int done, int total, String message) {
        boolean cancelled = db.sql("UPDATE jobs SET done = ?, total = ?, message = ? "
                        + "WHERE id = ? AND worker = ? AND state = 'running' RETURNING cancel_requested")
                .params(done, total, message, id, worker).query(Boolean.class).optional()
                .orElseThrow(() -> new JobContext.Stopped(false));
        if (cancelled) {
            throw new JobContext.Stopped(true);
        }
    }

    public void finish(long id, UUID worker, String state, String message) {
        db.sql("UPDATE jobs SET state = CASE WHEN again THEN 'queued' ELSE ? END, message = ?, "
                + "finished_at = CASE WHEN again THEN NULL ELSE now() END, "
                + "attempts = CASE WHEN again THEN 0 ELSE attempts END, cancel_requested = false, lease_until = NULL "
                + "WHERE id = ? AND worker = ? AND state = 'running'").params(state, message, id, worker).update();
    }

    /** Puts a job back for the next start, without counting the interruption as a failed try. */
    public void release(long id, UUID worker) {
        db.sql("UPDATE jobs SET state = 'queued', worker = NULL, lease_until = NULL, attempts = attempts - 1 "
                + "WHERE id = ? AND worker = ? AND state = 'running'").params(id, worker).update();
    }

    public void cancel(long id) {
        db.sql("UPDATE jobs SET cancel_requested = true, again = false, "
                + "finished_at = CASE WHEN state = 'queued' THEN now() END, "
                + "state = CASE WHEN state = 'queued' THEN 'cancelled' ELSE state END "
                + "WHERE id = ? AND state IN ('queued', 'running')").param(id).update();
    }

    public Optional<Job> find(long id) {
        return db.sql("SELECT " + COLUMNS + " FROM jobs WHERE id = ?").param(id).query(Job.class).optional();
    }

    public List<Job> recent() {
        return db.sql("SELECT " + COLUMNS + " FROM jobs ORDER BY id DESC LIMIT 20").query(Job.class).list();
    }
}
