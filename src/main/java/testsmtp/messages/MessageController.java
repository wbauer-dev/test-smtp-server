package testsmtp.messages;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import testsmtp.smtp.SmtpServer;

@RestController
@RequestMapping("/api")
class MessageController {

    /**
     * Mail HTML runs in a sandbox: no scripts, no access to this app's origin. Links may open in a
     * new tab, and images and styles may load from anywhere so mails look as they would in a client.
     */
    private static final String HTML_POLICY = "sandbox allow-popups allow-popups-to-escape-sandbox; "
            + "default-src 'none'; img-src * data: blob:; style-src * 'unsafe-inline'; font-src * data:";

    /** Downloads are never rendered as a page of this app, whatever their content type claims. */
    private static final String DOWNLOAD_POLICY = "sandbox; default-src 'none'";

    private static final MediaType MESSAGE_RFC822 = MediaType.parseMediaType("message/rfc822");

    private final MessageRepository messages;
    private final MessageEvents events;
    private final SmtpServer smtpServer;

    MessageController(MessageRepository messages, MessageEvents events, SmtpServer smtpServer) {
        this.messages = messages;
        this.events = events;
        this.smtpServer = smtpServer;
    }

    record ServerInfo(int smtpPort) {
    }

    @GetMapping("/server")
    ServerInfo server() {
        return new ServerInfo(smtpServer.getPort());
    }

    @GetMapping(path = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter events() {
        return events.subscribe();
    }

    @GetMapping("/messages")
    List<MessageSummary> list() throws IOException {
        return messages.list();
    }

    @GetMapping("/messages/{id}")
    ResponseEntity<MessageDetail> detail(@PathVariable String id) throws IOException {
        return ResponseEntity.of(messages.detail(id));
    }

    @GetMapping("/messages/{id}/raw")
    ResponseEntity<Resource> raw(@PathVariable String id) {
        return messages.file(id)
                .map(file -> ResponseEntity.ok()
                        .contentType(MESSAGE_RFC822)
                        .header(HttpHeaders.CONTENT_DISPOSITION, attachment(id + ".eml"))
                        .<Resource>body(new FileSystemResource(file)))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/messages/{id}/html")
    ResponseEntity<String> html(@PathVariable String id) throws IOException {
        return messages.html(id)
                .map(html -> ResponseEntity.ok()
                        .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                        .header("Content-Security-Policy", HTML_POLICY)
                        .header("X-Content-Type-Options", "nosniff")
                        .body(html))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/messages/{id}/attachments/{index}")
    ResponseEntity<byte[]> attachment(@PathVariable String id, @PathVariable int index) throws IOException {
        return download(messages.attachment(id, index).orElse(null));
    }

    /** Inline parts referenced as {@code cid:} URLs in the HTML body. */
    @GetMapping("/messages/{id}/cid/{contentId}")
    ResponseEntity<byte[]> inlinePart(@PathVariable String id, @PathVariable String contentId) throws IOException {
        return download(messages.inlinePart(id, contentId).orElse(null));
    }

    @DeleteMapping("/messages/{id}")
    ResponseEntity<Void> delete(@PathVariable String id) throws IOException {
        if (!messages.delete(id)) {
            return ResponseEntity.notFound().build();
        }
        events.changed();
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/messages")
    ResponseEntity<Void> deleteAll() throws IOException {
        messages.deleteAll();
        events.changed();
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<byte[]> download(MessageRepository.Content content) {
        if (content == null) {
            return ResponseEntity.notFound().build();
        }
        MediaType type;
        try {
            type = MediaType.parseMediaType(content.contentType());
        } catch (InvalidMediaTypeException e) {
            type = MediaType.APPLICATION_OCTET_STREAM;
        }
        return ResponseEntity.ok()
                .contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, attachment(content.filename()))
                .header("Content-Security-Policy", DOWNLOAD_POLICY)
                .header("X-Content-Type-Options", "nosniff")
                .body(content.data());
    }

    private static String attachment(String filename) {
        return ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString();
    }
}
