package tools.anta.photos.duplicates;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.anta.photos.jobs.JobContext;
import tools.anta.photos.jobs.JobHandler;
import tools.anta.photos.trash.Trash;

/** Moves the copies the user confirmed to the Recycle Bin, checking each one again first. */
@Component
public class DuplicateRemoval implements JobHandler {
    public static final String TYPE = "remove-duplicates";

    private final DuplicateStore store;
    private final Trash trash;
    private final TransactionTemplate transaction;

    DuplicateRemoval(DuplicateStore store, Trash trash, TransactionTemplate transaction) {
        this.store = store;
        this.trash = trash;
        this.transaction = transaction;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String run(JobContext job) {
        List<Candidate> copies = store.confirmed();
        int skipped = 0;
        for (int i = 0; i < copies.size(); i++) {
            job.progress(i, copies.size(), "Moving copies to the Recycle Bin");
            Candidate copy = copies.get(i);
            if (!store.stillConfirmed(copy.id())) {
                skipped++;
                continue;
            }
            List<Candidate> kept = store.keptWith(copy.id());
            String error = remove(copy, kept);
            skipped += error == null ? 0 : 1;
            transaction.executeWithoutResult(t -> store.removed(copy, kept.isEmpty() ? null : kept.getFirst().path(), error));
        }
        return "Moved to the Recycle Bin: %,d.".formatted(copies.size() - skipped)
                + (skipped == 0 ? "" : " Left alone: %,d.".formatted(skipped));
    }

    /** Returns why the file was left alone, or null if it is gone. */
    private String remove(Candidate copy, List<Candidate> kept) {
        try {
            if (Files.notExists(copy.file())) {
                return null; // recycled just before the app was killed
            }
            if (!copy.unchanged()) {
                return "The file changed since the search";
            }
            List<Candidate> safe = kept.stream().filter(Candidate::unchanged).toList();
            if (safe.isEmpty()) {
                return "The copy to keep is missing or changed";
            }
            for (Candidate c : safe) {
                if (Files.isSameFile(c.file(), copy.file())) {
                    return "This is the file being kept, seen through another folder";
                }
            }
            trash.accept(copy.file());
            return null;
        } catch (IOException | RuntimeException e) {
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }
}
