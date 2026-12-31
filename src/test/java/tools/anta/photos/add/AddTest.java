package tools.anta.photos.add;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.FileSystemUtils;
import tools.anta.photos.AppTest;

class AddTest extends AppTest {
    @Autowired
    private AddedPictures added;
    @Autowired
    private MockMvc web;

    @BeforeEach
    void clear() throws IOException {
        FileSystemUtils.deleteRecursively(added.folder());
    }

    private int drop(String name, String contents) throws Exception {
        return web.perform(put("/api/added").param("name", name).param("modified", "1600000000000")
                .header("X-Media-Manager", "1").content(contents)).andReturn().getResponse().getStatus();
    }

    private List<String> saved() throws IOException {
        try (Stream<Path> files = Files.walk(added.folder())) {
            return files.filter(Files::isRegularFile)
                    .map(f -> added.folder().relativize(f).toString().replace('\\', '/')).sorted().toList();
        }
    }

    @Test
    void droppedPicturesKeepTheirFolderAndDate() throws Exception {
        assertEquals(204, drop("Trip/Day 1/a.jpg", "one"));
        Path file = added.folder().resolve("Trip/Day 1/a.jpg");
        assertArrayEquals("one".getBytes(), Files.readAllBytes(file));
        assertEquals(1_600_000_000_000L, Files.getLastModifiedTime(file).toMillis());
        web.perform(get("/api/added")).andExpect(status().isOk()).andExpect(jsonPath("$.path").value(added.folder().toString()));
    }

    @Test
    void nothingIsReplacedOrSavedTwice() throws Exception {
        drop("a.jpg", "one");
        drop("a.jpg", "one");
        drop("a.jpg", "two");
        drop("a.jpg", "two");
        assertEquals(List.of("a (2).jpg", "a.jpg"), saved());
        assertEquals("one", Files.readString(added.folder().resolve("a.jpg")));
    }

    @Test
    void namesCannotLeaveTheFolder() throws Exception {
        for (String name : List.of("../a.jpg", "/a.jpg", "..\\a.jpg", "C:/a.jpg", "x/../../a.jpg", "./a.jpg")) {
            assertEquals(204, drop(name, name));
        }
        assertFalse(Files.exists(added.folder().resolveSibling("a.jpg")));
        assertEquals(List.of(".._a.jpg", "C_/a.jpg", "a (2).jpg", "a (3).jpg", "a.jpg", "x/a.jpg"), saved());
        assertEquals(415, drop("run.exe", "x"));
        assertEquals(415, drop("..", "x"));
    }

    @Test
    void namesWorkOnWindows() {
        assertEquals(Path.of("Trip_ 2020/_con.jpg"), AddedPictures.safe("Trip: 2020. /con.jpg"));
        assertThrows(IllegalArgumentException.class, () -> AddedPictures.safe("notes.txt"));
    }
}
