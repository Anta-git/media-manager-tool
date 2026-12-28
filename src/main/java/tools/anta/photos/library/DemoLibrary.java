package tools.anta.photos.library;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tools.anta.photos.PhotosProperties;
import tools.anta.photos.duplicates.DuplicateSearch;
import tools.anta.photos.jobs.JobQueue;

/** Fills an empty demo with its sample pictures. */
@Component
class DemoLibrary {
    private final PhotosProperties properties;
    private final PhotoStore store;
    private final JobQueue queue;

    DemoLibrary(PhotosProperties properties, PhotoStore store, JobQueue queue) {
        this.properties = properties;
        this.store = store;
        this.queue = queue;
    }

    @EventListener(ApplicationReadyEvent.class)
    void fill() {
        if (properties.demo() && store.stats().photos() == 0) {
            queue.add(FolderScan.TYPE, properties.demoPictures().toAbsolutePath().normalize().toString());
            queue.add(DuplicateSearch.TYPE, "");
        }
    }
}
