package tools.anta.photos.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.anta.photos.PhotosProperties;

/**
 * Keeps websites open in the same browser away from the library. The server only listens on this computer, but any page
 * can make the browser send requests to localhost.
 */
@Component
class LocalOnlyFilter extends OncePerRequestFilter {
    static final String HEADER = "X-Media-Manager";
    private final Set<String> hosts;
    private final boolean demo;

    LocalOnlyFilter(PhotosProperties properties) {
        hosts = properties.allowedHosts();
        demo = properties.demo();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String site = request.getHeader("Sec-Fetch-Site");
        boolean api = request.getRequestURI().startsWith("/api/");
        boolean reads = Set.of("GET", "HEAD").contains(request.getMethod());
        // A foreign host name means a site has pointed its own domain at this computer (DNS rebinding).
        if (!hosts.contains(request.getServerName())
                || api && site != null && !site.equals("same-origin") && !site.equals("none")
                // Other sites cannot set a custom header without permission, which is never given.
                || !reads && request.getHeader(HEADER) == null) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        if (demo && !reads) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Changes are turned off in the demo");
            return;
        }
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        chain.doFilter(request, response);
    }
}
