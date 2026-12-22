package testsmtp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import testsmtp.smtp.SmtpServer;

/** Sends a message over SMTP and reads it back through the REST API. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ApplicationTest {

    @TempDir
    static Path mails;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("smtp.port", () -> 0);
        registry.add("smtp.directory", () -> mails.toString());
    }

    @Autowired
    SmtpServer smtpServer;

    @Value("${local.server.port}")
    int httpPort;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void receivedMessageIsAvailableThroughTheApi() throws Exception {
        sendMail("Subject: Hello API\r\nContent-Type: text/html\r\n\r\n<p>Hi <a href=\"https://example.com\">there</a></p>");

        String list = get("/api/messages").body();
        assertTrue(list.contains("\"subject\":\"Hello API\""), list);
        assertTrue(list.contains("\"envelopeTo\":[\"bob@example.com\"]"), list);
        Matcher id = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(list);
        assertTrue(id.find(), list);

        HttpResponse<String> html = get("/api/messages/" + id.group(1) + "/html");
        assertEquals(200, html.statusCode());
        assertTrue(html.headers().firstValue("Content-Security-Policy").orElse("").startsWith("sandbox "));
        assertTrue(html.body().contains("<a href=\"https://example.com\">"), html.body());

        assertEquals(200, get("/api/messages/" + id.group(1) + "/raw").statusCode());
        assertEquals(404, get("/api/messages/20000101-000000-000-9999").statusCode());
        assertEquals("{\"smtpPort\":" + smtpServer.getPort() + "}", get("/api/server").body());

        HttpResponse<String> deleted = http.send(
                HttpRequest.newBuilder(uri("/api/messages/" + id.group(1))).DELETE().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(204, deleted.statusCode());
        assertEquals("[]", get("/api/messages").body());
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(uri(path)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + httpPort + path);
    }

    /** Sends all commands at once (the server supports pipelining) and waits for QUIT's reply. */
    private void sendMail(String message) throws IOException {
        try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), smtpServer.getPort())) {
            socket.setSoTimeout(5000);
            String commands = String.join("\r\n",
                    "EHLO test", "MAIL FROM:<alice@example.com>", "RCPT TO:<bob@example.com>", "DATA",
                    message, ".", "QUIT", "");
            socket.getOutputStream().write(commands.getBytes(StandardCharsets.UTF_8));
            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null && !line.startsWith("221")) {
                assertTrue(line.matches("^(2|3)\\d\\d[ -].*"), "unexpected reply: " + line);
            }
        }
    }
}
