package tools.anta.photos;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The whole app against a real database, emptied before each test. All tests share one start. */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class AppTest {
    @Autowired
    protected JdbcClient db;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.use(registry);
    }

    @BeforeEach
    void empty() {
        db.sql("TRUNCATE photos, tags, photo_tags, jobs, fingerprints, duplicates, removals RESTART IDENTITY").update();
    }
}
