package testsmtp;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Status and settings of the SMTP server. {@code PUT} takes JSON only, so other web pages cannot
 * send it from a visitor's browser without a CORS preflight, which this app does not allow.
 */
@RestController
@RequestMapping("/api/smtp")
class SmtpController {

    /** Both fields are optional; a missing field stays as it is. */
    record Settings(Boolean running, Integer port) {
    }

    private final SmtpService smtp;

    SmtpController(SmtpService smtp) {
        this.smtp = smtp;
    }

    @GetMapping
    SmtpService.Status status() {
        return smtp.status();
    }

    @PutMapping
    SmtpService.Status update(@RequestBody Settings settings) {
        if (settings.port() != null && (settings.port() < 1 || settings.port() > 65535)) {
            throw new IllegalArgumentException("Port must be between 1 and 65535");
        }
        if (Boolean.FALSE.equals(settings.running())) {
            smtp.stop();
        }
        if (settings.port() != null) {
            smtp.setPort(settings.port());
        }
        if (Boolean.TRUE.equals(settings.running())) {
            smtp.start();
        }
        return smtp.status();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalidSettings(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(SmtpService.PortUnavailableException.class)
    ProblemDetail portUnavailable(SmtpService.PortUnavailableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }
}
