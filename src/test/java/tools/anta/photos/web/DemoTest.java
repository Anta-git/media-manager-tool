package tools.anta.photos.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.servlet.ServletException;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.anta.photos.PhotosProperties;

class DemoTest {
    private final LocalOnlyFilter filter = new LocalOnlyFilter(new PhotosProperties(Path.of("x"), "", false,
            Duration.ofSeconds(1), Set.of("demo.example"), Path.of("pictures")));

    @ParameterizedTest
    @CsvSource({"GET, demo.example, 200", "HEAD, demo.example, 200", "POST, demo.example, 403", "PUT, demo.example, 403",
        "DELETE, demo.example, 403", "GET, other.example, 403"})
    void visitorsCanOnlyLook(String method, String host, int expected) throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/photos");
        request.setServerName(host);
        request.addHeader(LocalOnlyFilter.HEADER, "1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        assertEquals(expected, response.getStatus());
    }
}
