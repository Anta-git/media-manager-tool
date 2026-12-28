package tools.anta.photos.jobs;

/** What a running job can see of the queue. */
public interface JobContext {
    String argument();

    /**
     * Saves progress and checks that the job should carry on. Call it inside the transaction that saves the work: if
     * another worker has taken over, it throws and that work is rolled back.
     */
    void progress(int done, int total, String message);

    /** Thrown to unwind a job that was cancelled, or that now belongs to another worker. */
    class Stopped extends RuntimeException {
        final boolean cancelled;

        Stopped(boolean cancelled) {
            super(cancelled ? "The job was cancelled" : "The job was taken over by another worker");
            this.cancelled = cancelled;
        }
    }
}
