package tools.anta.photos.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.anta.photos.AppTest;
import tools.anta.photos.jobs.JobContext;

class LibraryTest extends AppTest {
    @TempDir
    Path folder;
    @Autowired
    private FolderScan scan;
    @Autowired
    private PhotoStore store;
    @Autowired
    private MockMvc web;

    private Path picture(String name, int width, int height) throws IOException {
        Path file = folder.resolve(name);
        Files.createDirectories(file.getParent());
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, width / 2, height); // left half red, right half black
        g.dispose();
        ImageIO.write(image, FolderScan.extension(name).equals("png") ? "png" : "jpeg", file.toFile());
        return file;
    }

    private String scan() throws Exception {
        return scan(() -> { });
    }

    /** Runs a scan directly, calling back at each progress report. */
    private String scan(Runnable onProgress) throws Exception {
        return scan.run(new JobContext() {
            @Override
            public String argument() {
                return folder.toString();
            }

            @Override
            public void progress(int done, int total, String message) {
                onProgress.run();
            }
        });
    }

    private Photo only(String search) {
        PhotoStore.Page page = store.search(search, PhotoStore.Sort.NEWEST, 0);
        assertEquals(1, page.total(), search);
        return page.photos().getFirst();
    }

    @Test
    void scanFindsPicturesAndSkipsTheRest() throws Exception {
        picture("trip/IMG_20210405_101530.jpg", 600, 400);
        picture("$RECYCLE.BIN/old.png", 10, 10);
        Files.writeString(folder.resolve("notes.txt"), "hello");
        Files.writeString(folder.resolve("broken.png"), "<html>not found</html>");

        assertEquals("2 pictures found, 2 new or changed, 0 removed, 1 unreadable", scan());
        Photo photo = only("year:2021 width:600 orientation:landscape folder:trip");
        assertEquals("file name", photo.dateSource());
        assertNotNull(only("broken").error());
        assertEquals("2 pictures found, 0 new or changed, 0 removed, 0 unreadable", scan());
    }

    @Test
    void rescanKeepsWhatTheUserAdded() throws Exception {
        Path file = picture("a.png", 50, 50);
        scan();
        long id = only("a").id();
        store.setFavorite(id, true);
        store.addTag(id, "Red  Things");

        picture("a.png", 80, 40);
        scan();
        assertEquals(id, only("\"red things\" favorite:yes width:80").id());

        Files.move(file, folder.resolveSibling(folder.getFileName() + "-away.png"));
        assertTrue(scan().contains("1 removed"));
        assertEquals(0, store.search("", PhotoStore.Sort.NEWEST, 0).total());

        Files.move(folder.resolveSibling(folder.getFileName() + "-away.png"), file);
        scan();
        assertEquals(id, only("\"red things\" favorite:yes").id());
    }

    @Test
    void anInterruptedScanCarriesOn() throws Exception {
        for (int i = 0; i < 250; i++) {
            picture("p" + i + ".png", 4, 4);
        }
        int[] reports = {0};
        assertThrows(IllegalStateException.class, () -> scan(() -> {
            if (++reports[0] == 4) { // listing, ready, first batch, then stop at the second
                throw new IllegalStateException("power cut");
            }
        }));
        assertEquals(100, store.stats().photos());
        assertEquals("250 pictures found, 150 new or changed, 0 removed, 0 unreadable", scan());
        assertEquals(250, store.stats().photos());
    }

    @Test
    void sidewaysPhotosAreTurned() throws Exception {
        Path file = picture("phone.jpg", 600, 400);
        Files.write(file, withOrientation(Files.readAllBytes(file), 6)); // turn right: red moves from left to top
        scan();
        Photo photo = only("phone");
        assertEquals(List.of(400, 600), List.of(photo.width(), photo.height()));

        Path thumbnail = folder.resolve("thumb.jpg");
        Images.thumbnail(file, thumbnail, 300);
        BufferedImage image = ImageIO.read(thumbnail.toFile());
        assertEquals(List.of(200, 300), List.of(image.getWidth(), image.getHeight()));
        assertTrue(new Color(image.getRGB(100, 40)).getRed() > 200);
        assertTrue(new Color(image.getRGB(100, 260)).getRed() < 50);
    }

    /** Adds a minimal EXIF block after the start of a JPEG. */
    private static byte[] withOrientation(byte[] jpeg, int orientation) throws IOException {
        byte[] tiff = {'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0, 0, 0, 0, 0};
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2);
        out.write(new byte[] {(byte) 0xFF, (byte) 0xE1, 0, (byte) (2 + 6 + tiff.length)});
        out.write("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        out.write(tiff);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    @Test
    void theApiSearchesTagsAndServesPictures() throws Exception {
        picture("beach.png", 900, 300);
        scan();
        long id = only("beach").id();

        web.perform(post("/api/photos/{id}/tags", id).header("X-Media-Manager", "1")
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Summer\"}")).andExpect(status().isOk());
        web.perform(get("/api/photos").param("q", "summer")).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.photos[0].name").value("beach.png"));
        web.perform(get("/api/tags")).andExpect(jsonPath("$[0].name").value("summer"));
        web.perform(get("/api/photos/{id}/thumbnail", id)).andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"));
        web.perform(get("/api/photos/{id}/file", id).header("Range", "bytes=0-3")).andExpect(status().isPartialContent())
                .andExpect(content().bytes(new byte[] {(byte) 0x89, 'P', 'N', 'G'}));
        web.perform(get("/api/photos").param("q", "(oops")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.position").value(0));
        web.perform(get("/api/photos/999999")).andExpect(status().isNotFound());
    }

    @Test
    void otherWebsitesAreRefused() throws Exception {
        web.perform(get("/api/stats")).andExpect(status().isOk()).andExpect(header().string("X-Frame-Options", "DENY"));
        web.perform(get("/api/stats").header("Sec-Fetch-Site", "cross-site")).andExpect(status().isForbidden());
        web.perform(get("/api/stats").with(r -> {
            r.setServerName("evil.example");
            return r;
        })).andExpect(status().isForbidden());
        web.perform(put("/api/photos/1/favorite").contentType(MediaType.APPLICATION_JSON).content("{\"on\":true}"))
                .andExpect(status().isForbidden());
    }
}
