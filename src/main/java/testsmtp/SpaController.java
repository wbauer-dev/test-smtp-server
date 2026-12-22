package testsmtp;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Serves the Angular app for its own routes, so deep links and page reloads work. */
@Controller
class SpaController {

    @GetMapping("/messages/{id}")
    String message() {
        return "forward:/index.html";
    }
}
