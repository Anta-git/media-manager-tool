package tools.anta.photos.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** The addresses inside the page, so reloading one of them works. */
@Controller
class Pages {
    @GetMapping("/duplicates")
    String page() {
        return "forward:/index.html";
    }
}
