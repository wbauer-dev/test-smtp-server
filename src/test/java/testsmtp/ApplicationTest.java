package testsmtp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Drives the running application through SMTP and its REST API. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ApplicationTest {

    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();

    @TempDir
    static Path mails;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("smtp.port", () -> 0);
        registry.add("smtp.directory", () -> mails.toString());
    }

    @Autowired
    SmtpService smtp;

    @Value("${local.server.port}")
    int httpPort;

    private final HttpClient http = HttpClient.newHttpClient();

    /** The tests share one application and mail directory. */
    @BeforeEach
    void deleteAllMessages() throws Exception {
        http.send(HttpRequest.newBuilder(uri("/api/messages")).DELETE().build(), HttpResponse.BodyHandlers.discarding());
    }

    @Test
    void receivedMessageIsAvailableThroughTheApi() throws Exception {
        sendMail(smtp.status().port(),
                "Subject: Hello API\r\nContent-Type: text/html\r\n\r\n<p>Hi <a href=\"https://example.com\">there</a></p>");

        String list = get("/api/messages").body();
        assertTrue(list.contains("\"subject\":\"Hello API\""), list);
        assertTrue(list.contains("\"envelopeTo\":[\"bob@example.com\"]"), list);
        Matcher id = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(list);
        assertTrue(id.find(), list);

        assertEquals(200, get("/api/messages/" + id.group(1)).statusCode());
        HttpResponse<String> html = get("/api/messages/" + id.group(1) + "/html");
        assertEquals(200, html.statusCode());
        assertTrue(html.headers().firstValue("Content-Security-Policy").orElse("").startsWith("sandbox "));
        assertTrue(html.body().contains("<a href=\"https://example.com\">"), html.body());

        assertEquals(200, get("/api/messages/" + id.group(1) + "/raw").statusCode());
        assertEquals(404, get("/api/messages/20000101-000000-000-9999").statusCode());

        HttpResponse<String> deleted = http.send(
                HttpRequest.newBuilder(uri("/api/messages/" + id.group(1))).DELETE().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(204, deleted.statusCode());
        assertEquals("[]", get("/api/messages").body());
    }

    /** Windows refuses while another program has the file open; here a read-only directory stands in. */
    @Test
    void saysWhyAMessageCannotBeDeleted() throws Exception {
        assumeTrue(Files.getFileStore(mails).supportsFileAttributeView("posix"), "needs POSIX permissions");
        sendMail(smtp.status().port(), "Subject: Locked\r\n\r\nHello");
        Matcher id = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(get("/api/messages").body());
        assertTrue(id.find());

        Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(mails);
        Files.setPosixFilePermissions(mails, PosixFilePermissions.fromString("r-xr-xr-x"));
        try {
            assumeFalse(Files.isWritable(mails), "permissions do not apply, e.g. when running as root");
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(uri("/api/messages/" + id.group(1))).DELETE().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(409, response.statusCode());
            assertTrue(response.body().contains("\"title\":\"Message could not be deleted\""), response.body());
            assertTrue(response.body().contains("\"detail\":\"" + mails.resolve(id.group(1) + ".eml") + ": access denied\""),
                    response.body());
        } finally {
            Files.setPosixFilePermissions(mails, permissions);
        }
    }

    @Test
    void smtpServerCanBeStoppedStartedAndMoved() throws Exception {
        String status = get("/api/smtp").body();
        assertTrue(status.contains("\"running\":true"), status);

        assertEquals(200, put("/api/smtp", "{\"running\":false}").statusCode());
        int stoppedPort = smtp.status().port();
        assertFalse(smtp.status().running());
        assertThrows(ConnectException.class, () -> new Socket(LOOPBACK, stoppedPort).close());

        int newPort = freePort();
        HttpResponse<String> started = put("/api/smtp", "{\"running\":true,\"port\":" + newPort + "}");
        assertEquals(200, started.statusCode());
        assertTrue(started.body().contains("\"running\":true,\"port\":" + newPort), started.body());
        sendMail(newPort, "Subject: After the move\r\n\r\nHello");
        assertTrue(get("/api/messages").body().contains("After the move"));

        try (ServerSocket taken = new ServerSocket(0, 50, LOOPBACK)) {
            HttpResponse<String> conflict = put("/api/smtp", "{\"port\":" + taken.getLocalPort() + "}");
            assertEquals(409, conflict.statusCode());
            assertTrue(conflict.body().contains("is not available"), conflict.body());
        }
        assertTrue(smtp.status().running(), "keeps running on the old port");
        assertEquals(newPort, smtp.status().port());

        assertEquals(400, put("/api/smtp", "{\"port\":70000}").statusCode());
        HttpResponse<String> notJson = http.send(
                HttpRequest.newBuilder(uri("/api/smtp")).header("Content-Type", "text/plain")
                        .PUT(HttpRequest.BodyPublishers.ofString("{\"running\":false}")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(415, notJson.statusCode(), "only JSON, which other sites cannot send without CORS");
        assertTrue(smtp.status().running());
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(uri(path)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> put(String path, String json) throws IOException, InterruptedException {
        return http.send(
                HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString(json)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + httpPort + path);
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 50, LOOPBACK)) {
            return socket.getLocalPort();
        }
    }

    /** Sends all commands at once (the server supports pipelining) and waits for QUIT's reply. */
    private static void sendMail(int port, String message) throws IOException {
        try (Socket socket = new Socket(LOOPBACK, port)) {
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
