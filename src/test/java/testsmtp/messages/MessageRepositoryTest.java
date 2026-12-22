package testsmtp.messages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MessageRepositoryTest {

    private static final String ID = "20261222-100000-000-0001";

    @TempDir
    Path dir;

    private MessageRepository repository;

    @BeforeEach
    void setUp() throws IOException {
        repository = new MessageRepository(dir);
        String subject = "=?UTF-8?B?" + Base64.getEncoder().encodeToString("Grüße".getBytes(StandardCharsets.UTF_8)) + "?=";
        Files.writeString(dir.resolve(ID + ".eml"), String.join("\r\n",
                "Return-Path: <alice@example.com>",
                "X-Envelope-To: <bob@example.com>",
                "X-Envelope-To: <hidden@example.com>",
                "From: =?UTF-8?Q?Al=C3=AFce?= <alice@example.com>",
                "To: Bob <bob@example.com>",
                "Subject: " + subject,
                "Date: Tue, 22 Dec 2026 10:00:00 +0100",
                "MIME-Version: 1.0",
                "Content-Type: multipart/mixed; boundary=\"mixed\"",
                "",
                "--mixed",
                "Content-Type: multipart/related; boundary=\"related\"",
                "",
                "--related",
                "Content-Type: multipart/alternative; boundary=\"alt\"",
                "",
                "--alt",
                "Content-Type: text/plain; charset=UTF-8",
                "",
                "Hello Bob",
                "--alt",
                "Content-Type: text/html; charset=UTF-8",
                "",
                "<html><head><title>Hi</title></head><body><img src=\"cid:logo@example\"></body></html>",
                "--alt--",
                "--related",
                "Content-Type: image/png",
                "Content-ID: <logo@example>",
                "Content-Transfer-Encoding: base64",
                "",
                "iVBORw0KGgo=",
                "--related--",
                "--mixed",
                "Content-Type: text/plain; name=\"notes.txt\"",
                "Content-Disposition: attachment; filename=\"notes.txt\"",
                "",
                "attached text",
                "--mixed--",
                ""));
        Files.writeString(dir.resolve("not-a-message.txt"), "ignored");
    }

    @Test
    void listsMessagesWithDecodedHeaders() throws IOException {
        List<MessageSummary> list = repository.list();

        assertEquals(1, list.size());
        MessageSummary message = list.get(0);
        assertEquals(ID, message.id());
        assertEquals("Grüße", message.subject());
        assertEquals("Alïce <alice@example.com>", message.from());
        assertEquals(List.of("Bob <bob@example.com>"), message.to());
        assertEquals("alice@example.com", message.envelopeFrom());
        assertEquals(List.of("bob@example.com", "hidden@example.com"), message.envelopeTo());
    }

    @Test
    void parsesBodiesAndAttachments() throws IOException {
        MessageDetail detail = repository.detail(ID).orElseThrow();

        assertEquals("Hello Bob", detail.text().strip());
        assertTrue(detail.hasHtml());
        assertNull(detail.parseError());
        assertEquals("Tue, 22 Dec 2026 10:00:00 +0100", detail.date());
        assertEquals(2, detail.attachments().size());
        assertEquals(new MessageDetail.Attachment(0, "attachment-1", "image/png", 8, "logo@example"),
                detail.attachments().get(0));
        assertEquals(new MessageDetail.Attachment(1, "notes.txt", "text/plain", 13, null),
                detail.attachments().get(1));
        assertTrue(detail.headers().contains(new MessageDetail.Header("To", "Bob <bob@example.com>")));
    }

    @Test
    void servesHtmlAndParts() throws IOException {
        String html = repository.html(ID).orElseThrow();
        assertTrue(html.startsWith("<html><head><base target=\"_blank\"><title>"), html);
        assertTrue(html.contains("<img src=\"cid/logo@example\">"), html);

        assertEquals("attached text", new String(repository.attachment(ID, 1).orElseThrow().data(), StandardCharsets.UTF_8));
        assertEquals("image/png", repository.inlinePart(ID, "logo@example").orElseThrow().contentType());
        assertTrue(repository.attachment(ID, 2).isEmpty());
    }

    @Test
    void rejectsIdsOutsideTheMessageNamingScheme() throws IOException {
        assertTrue(repository.detail("../" + ID).isEmpty());
        assertTrue(repository.file("not-a-message").isEmpty());
        assertFalse(repository.delete("../" + ID));
    }

    @Test
    void deletesMessages() throws IOException {
        assertTrue(repository.delete(ID));
        assertTrue(repository.list().isEmpty());
        assertTrue(Files.exists(dir.resolve("not-a-message.txt")), "other files stay");
    }

    /**
     * Windows cannot delete a file that is open, so reading a message must leave its file closed.
     * Linux can, so there the test also looks at the files this process has open.
     */
    @Test
    void closesTheFileAfterReading() throws IOException {
        repository.list();
        repository.detail(ID);
        repository.html(ID);
        repository.attachment(ID, 1);
        repository.inlinePart(ID, "logo@example");

        assertFalse(isOpen(dir.resolve(ID + ".eml")), "the message file is still open");
        assertTrue(repository.delete(ID));
    }

    @Test
    void addsBaseTargetWithoutHeadElement() {
        assertEquals("<base target=\"_blank\"><p>Hi</p>", MessageRepository.prepareHtml("<p>Hi</p>"));
    }

    /** Whether this process has the file open; false where the system does not say (no /proc). */
    private static boolean isOpen(Path file) throws IOException {
        Path descriptors = Path.of("/proc/self/fd");
        if (!Files.isDirectory(descriptors)) {
            return false;
        }
        Path target = file.toRealPath();
        try (Stream<Path> stream = Files.list(descriptors)) {
            return stream.anyMatch(descriptor -> {
                try {
                    return Files.readSymbolicLink(descriptor).equals(target);
                } catch (IOException e) {
                    return false; // closed meanwhile
                }
            });
        }
    }
}
