package tools.anta.photos.jobs;

/**
 * Work that can be interrupted at any point and run again. A handler must be idempotent: after a crash the job is
 * started from the top, and should skip whatever the database shows is already finished.
 */
public interface JobHandler {
    String type();

    /** Returns a sentence describing the result. */
    String run(JobContext context) throws Exception;
}
