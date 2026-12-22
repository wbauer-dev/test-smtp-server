package testsmtp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SmtpServerTest {

    @TempDir
    Path dir;

    private SmtpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = new SmtpServer(dir).port(0).maxMessageSize(10_000).quiet(true);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.close();
    }

    @Test
    void storesMessageWithEnvelopeHeaders() throws IOException {
        try (Client c = new Client(server.getPort())) {
            c.expect(220);
            assertTrue(c.command("EHLO client.test", 250).contains("SIZE 10000"));
            c.command("MAIL FROM:<alice@example.com>", 250);
            c.command("RCPT TO:<bob@example.com>", 250);
            c.command("RCPT TO:<carol@example.com>", 250);
            c.command("DATA", 354);
            c.send("Subject: Hello\r\n\r\nFirst line\r\n..starts with a dot\r\n.");
            assertTrue(c.expect(250).contains(".eml"));
            c.command("QUIT", 221);
        }

        String mail = readSingleMessage();
        assertTrue(mail.startsWith("Return-Path: <alice@example.com>\r\n"
                + "X-Envelope-To: <bob@example.com>\r\n"
                + "X-Envelope-To: <carol@example.com>\r\n"
                + "Received: from client.test ([127.0.0.1])\r\n"), mail);
        assertTrue(mail.endsWith("\r\nSubject: Hello\r\n\r\nFirst line\r\n.starts with a dot\r\n"), mail);
    }

    @Test
    void keepsEightBitContentAndNormalizesLineEndings() throws IOException {
        try (Client c = new Client(server.getPort())) {
            c.expect(220);
            c.command("EHLO client.test", 250);
            c.command("MAIL FROM:<alice@example.com> BODY=8BITMIME", 250);
            c.command("RCPT TO:<bob@example.com>", 250);
            c.command("DATA", 354);
            c.sendRaw("Subject: Grüße\nBody äöü\n.\n".getBytes(StandardCharsets.UTF_8));
            c.expect(250);
        }

        assertTrue(readSingleMessage().endsWith("\r\nSubject: Grüße\r\nBody äöü\r\n"));
    }

    @Test
    void supportsPipelining() throws IOException {
        try (Client c = new Client(server.getPort())) {
            c.expect(220);
            c.send("EHLO client.test\r\nMAIL FROM:<a@example.com>\r\nRCPT TO:<b@example.com>\r\nDATA");
            c.expect(250);
            c.expect(250);
            c.expect(250);
            c.expect(354);
            c.send("Subject: pipelined\r\n.\r\nQUIT");
            c.expect(250);
            c.expect(221);
        }

        assertTrue(readSingleMessage().endsWith("\r\nSubject: pipelined\r\n"));
    }

    @Test
    void storesEachMessageOfASessionSeparately() throws IOException {
        try (Client c = new Client(server.getPort())) {
            c.expect(220);
            c.command("HELO client.test", 250);
            for (int i = 1; i <= 2; i++) {
                c.command("MAIL FROM:<a@example.com>", 250);
                c.command("RCPT TO:<b@example.com>", 250);
                c.command("DATA", 354);
                c.send("Subject: message " + i + "\r\n.");
                c.expect(250);
            }
        }

        List<Path> files = files();
        assertEquals(2, files.size(), files.toString());
        assertTrue(read(files.get(0)).endsWith("Subject: message 1\r\n"));
        assertTrue(read(files.get(1)).endsWith("Subject: message 2\r\n"));
    }

    @Test
    void rejectsCommandsOutOfSequence() throws IOException {
        try (Client c = new Client(server.getPort())) {
            c.expect(220);
            c.command("RCPT TO:<b@example.com>", 503);
            c.command("DATA", 503);
            c.command("MAIL FROM:<a@example.com>", 250);
            c.command("MAIL FROM:<a@example.com>", 503);
            c.command("DATA", 503);
            c.command("RSET", 250);
            c.command("RCPT TO:<b@example.com>", 503);
            c.command("MAIL <a@example.com>", 501);
            c.command("EHLO", 501);
            c.command("STARTTLS", 454);
            c.command("FOO", 502);
            c.command("QUIT", 221);
        }

        assertTrue(files().isEmpty());
    }

    @Test
    void rejectsMessagesOverSizeLimitAndStaysUsable() throws IOException {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            body.append("0123456789012345678901234567890123456789012345678901234567890123456789\r\n");
        }
        try (Client c = new Client(server.getPort())) {
            c.expect(220);
            c.command("EHLO client.test", 250);
            c.command("MAIL FROM:<a@example.com> SIZE=20000", 552);
            c.command("MAIL FROM:<a@example.com>", 250);
            c.command("RCPT TO:<b@example.com>", 250);
            c.command("DATA", 354);
            c.send("Subject: big\r\n\r\n" + body + ".");
            c.expect(552);
            c.command("NOOP", 250);
            c.command("MAIL FROM:<a@example.com>", 250);
        }

        assertTrue(files().isEmpty(), "no message and no temp file may remain");
    }

    @Test
    void acceptsAnyCredentials() throws IOException {
        try (Client c = new Client(server.getPort())) {
            c.expect(220);
            assertTrue(c.command("EHLO client.test", 250).contains("AUTH PLAIN LOGIN"));
            c.command("AUTH PLAIN " + base64("\0user\0secret"), 235);
            c.command("AUTH PLAIN", 334);
            c.command(base64("\0user\0secret"), 235);
            c.command("AUTH LOGIN", 334);
            c.command(base64("user"), 334);
            c.command(base64("secret"), 235);
            c.command("AUTH LOGIN", 334);
            c.command("*", 501);
            c.command("AUTH CRAM-MD5", 504);
        }
    }

    private String readSingleMessage() throws IOException {
        List<Path> files = files();
        assertEquals(1, files.size(), files.toString());
        assertTrue(files.get(0).getFileName().toString().endsWith(".eml"));
        return read(files.get(0));
    }

    /** All files in the mail directory, temp files included. */
    private List<Path> files() throws IOException {
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.sorted().collect(Collectors.toList());
        }
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private static String base64(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    /** Minimal SMTP client for driving the server line by line. */
    private static final class Client implements AutoCloseable {

        private final Socket socket;
        private final BufferedReader reader;
        private final OutputStream out;

        Client(int port) throws IOException {
            socket = new Socket(InetAddress.getLoopbackAddress(), port);
            socket.setSoTimeout(5000);
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = socket.getOutputStream();
        }

        String command(String line, int expectedCode) throws IOException {
            send(line);
            return expect(expectedCode);
        }

        void send(String text) throws IOException {
            sendRaw((text + "\r\n").getBytes(StandardCharsets.UTF_8));
        }

        void sendRaw(byte[] bytes) throws IOException {
            out.write(bytes);
            out.flush();
        }

        /** Reads one reply, which may span several lines, and checks its code. */
        String expect(int expectedCode) throws IOException {
            StringBuilder reply = new StringBuilder();
            String line;
            do {
                line = reader.readLine();
                assertNotNull(line, "connection closed while waiting for " + expectedCode);
                reply.append(line).append('\n');
            } while (line.length() > 3 && line.charAt(3) == '-');
            assertEquals(String.valueOf(expectedCode), line.substring(0, 3), reply.toString());
            return reply.toString();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
