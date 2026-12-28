package tools.anta.photos.duplicates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import tools.anta.photos.AppTest;
import tools.anta.photos.duplicates.DuplicateStore.Copy;
import tools.anta.photos.duplicates.DuplicateStore.Group;
import tools.anta.photos.duplicates.Signatures.Pair;
import tools.anta.photos.jobs.JobContext;
import tools.anta.photos.jobs.JobHandler;
import tools.anta.photos.library.FolderScan;

class DuplicatesTest extends AppTest {
    @TempDir
    Path folder;
    @TempDir
    Path bin;
    @Autowired
    private FolderScan scan;
    @Autowired
    private DuplicateSearch search;
    @Autowired
    private DuplicateStore store;
    @Autowired
    private TransactionTemplate transaction;
    private DuplicateRemoval removal;

    @BeforeEach
    void setUp() {
        removal = new DuplicateRemoval(store, file -> Files.move(file, bin.resolve(file.getFileName())), transaction);
    }

    private String run(JobHandler handler) throws Exception {
        return handler.run(new JobContext() {
            @Override
            public String argument() {
                return folder.toString();
            }

            @Override
            public void progress(int done, int total, String message) {
            }
        });
    }

    private void save(BufferedImage image, String name) throws IOException {
        ImageIO.write(image, name.substring(name.indexOf('.') + 1), folder.resolve(name).toFile());
    }

    private String find() throws Exception {
        run(scan);
        return run(search);
    }

    private Set<String> group(int index) {
        return store.page(0).shown().get(index).stream().map(c -> c.match() + " " + c.name()).collect(Collectors.toSet());
    }

    private Copy copy(String name) {
        return store.page(0).shown().stream().flatMap(List::stream).filter(c -> c.name().equals(name)).findFirst().orElseThrow();
    }

    private void fill() throws IOException {
        BufferedImage image = PictureMatcherTest.drawing(1);
        save(image, "a.png");
        save(image, "a.jpg");
        Files.copy(folder.resolve("a.jpg"), folder.resolve("a-copy.jpg"));
        save(PictureMatcherTest.drawing(2), "other.png");
        BufferedImage edit = new BufferedImage(900, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = edit.createGraphics();
        g.drawImage(image, 0, 0, null);
        g.setColor(Color.WHITE);
        g.fillRect(300, 300, 10, 10);
        g.dispose();
        save(edit, "edited.png");
    }

    @Test
    void copiesAreGroupedUnderTheBestOne() throws Exception {
        fill();
        assertEquals("Pictures with copies: 1. Extra files: 2.", find());
        assertEquals(Set.of("best a.png", "picture a.jpg", "picture a-copy.jpg"), group(0));
    }

    @Test
    void identicalFilesAreFoundWithoutLookingAtThem() throws Exception {
        for (String name : List.of("x.png", "y.png")) {
            save(new BufferedImage(5, 5, BufferedImage.TYPE_INT_RGB), name);
        }
        assertEquals("Pictures with copies: 1. Extra files: 1.", find());
        assertEquals(Set.of("best x.png", "exact y.png"), group(0));
    }

    @Test
    void removalTakesOnlyWhatWasConfirmed() throws Exception {
        fill();
        find();
        assertFalse(store.confirmRemoval(1));
        assertTrue(store.setKeep(copy("a-copy.jpg").id(), true));
        assertTrue(store.confirmRemoval(1));
        assertEquals("Moved to the Recycle Bin: 1.", run(removal));
        assertTrue(Files.exists(bin.resolve("a.jpg")));
        assertTrue(Files.exists(folder.resolve("a-copy.jpg")) && Files.exists(folder.resolve("a.png")));
        assertEquals(1, store.removals().size());
    }

    @Test
    void oneCopyAlwaysStays() throws Exception {
        fill();
        find();
        assertFalse(store.setKeep(copy("a.png").id(), false));
        assertTrue(store.setKeep(copy("a.jpg").id(), true));
        assertTrue(store.setKeep(copy("a.png").id(), false));
        assertFalse(store.setKeep(copy("a.jpg").id(), false));
    }

    @Test
    void filesThatChangedAreLeftAlone() throws Exception {
        fill();
        find();
        assertTrue(store.confirmRemoval(2));
        Files.setLastModifiedTime(folder.resolve("a.png"), FileTime.from(1, TimeUnit.DAYS)); // the one to keep
        assertEquals("Moved to the Recycle Bin: 0. Left alone: 2.", run(removal));
        assertEquals("The copy to keep is missing or changed", store.removals().getFirst().error());

        // Even once a scan has caught up with the change, the old comparison no longer counts.
        run(scan);
        assertEquals(0, store.page(0).groups());
        assertFalse(store.confirmRemoval(2));
    }

    @Test
    void aRestartedRemovalFinishes() throws Exception {
        fill();
        find();
        assertTrue(store.confirmRemoval(2));
        Files.delete(folder.resolve("a.jpg")); // recycled, then the app was killed before saving that
        assertEquals("Moved to the Recycle Bin: 2.", run(removal));
        assertEquals(0, store.page(0).groups());
        assertEquals(List.of(), store.confirmed());
    }

    @Test
    void chainsAreNotTrusted() {
        Candidate a = candidate(1, 300);
        Candidate b = candidate(2, 200);
        Candidate c = candidate(3, 100);
        Set<Pair> same = new HashSet<>(List.of(new Pair(a, b), new Pair(b, a), new Pair(b, c), new Pair(c, b)));
        assertEquals(List.of(new Group(a, List.of(), List.of(b))), DuplicateSearch.group(same));
    }

    private static Candidate candidate(long id, int width) {
        return new Candidate(id, "/" + id + ".png", "png", 1, 1, width, width, LocalDateTime.MIN);
    }

    @Test
    void theDatabaseRefusesToRemoveAKeptFile() throws Exception {
        fill();
        find();
        assertThrows(RuntimeException.class, () -> db.sql("UPDATE duplicates SET removing = true").update());
    }
}
