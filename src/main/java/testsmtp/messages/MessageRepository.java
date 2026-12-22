package testsmtp.messages;

import jakarta.mail.Header;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.InternetHeaders;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeUtility;
import jakarta.mail.util.SharedFileInputStream;
import java.io.BufferedInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Reads, parses and deletes the .eml files the SMTP server stores. */
public class MessageRepository {

    /** Matches the file names {@code MailStore} creates, without ".eml"; anything else is rejected. */
    private static final Pattern ID = Pattern.compile("\\d{8}-\\d{6}-\\d{3}-\\d{4,}");
    private static final String SUFFIX = ".eml";
    private static final Pattern HEAD_TAG = Pattern.compile("<head(\\s[^>]*)?>", Pattern.CASE_INSENSITIVE);
    private static final Pattern CID_URL = Pattern.compile("(?<=[\"'(=\\s])cid:", Pattern.CASE_INSENSITIVE);

    private final Path directory;
    private final Session session;

    /** A decoded message part, ready for download. */
    public record Content(String filename, String contentType, byte[] data) {
    }

    public MessageRepository(Path directory) {
        this.directory = directory;
        Properties properties = new Properties();
        properties.setProperty("mail.mime.decodefilename", "true");
        properties.setProperty("mail.mime.decodeparameters", "true");
        this.session = Session.getInstance(properties);
    }

    /** All messages, newest first. */
    public List<MessageSummary> list() throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        List<Path> files;
        try (Stream<Path> stream = Files.list(directory)) {
            files = stream.filter(file -> idOf(file) != null).toList();
        }
        List<MessageSummary> messages = new ArrayList<>();
        for (Path file : files) {
            try {
                messages.add(summary(file));
            } catch (NoSuchFileException e) {
                // deleted while listing
            }
        }
        messages.sort(Comparator.comparing(MessageSummary::id).reversed());
        return messages;
    }

    public Optional<MessageDetail> detail(String id) throws IOException {
        return read(id, (message, file) -> {
            Parts parts = new Parts();
            try {
                collect(message, parts);
            } catch (MessagingException | IOException e) {
                parts.error = e.getMessage();
            }
            List<MessageDetail.Header> headers = new ArrayList<>();
            for (Header header : Collections.list(message.getAllHeaders())) {
                headers.add(new MessageDetail.Header(header.getName(), MimeUtility.unfold(header.getValue())));
            }
            List<MessageDetail.Attachment> attachments = new ArrayList<>();
            for (int i = 0; i < parts.attachments.size(); i++) {
                Part part = parts.attachments.get(i);
                attachments.add(new MessageDetail.Attachment(
                        i, filename(part, i), contentType(part), decodedSize(part), contentId(part)));
            }
            InternetHeaders envelope = headersOf(message);
            return new MessageDetail(
                    id,
                    Files.getLastModifiedTime(file).toInstant(),
                    Files.size(file),
                    String.join(", ", addresses(envelope, "From")),
                    addresses(envelope, "To"),
                    addresses(envelope, "Cc"),
                    addresses(envelope, "Reply-To"),
                    text(envelope, "Subject"),
                    text(envelope, "Date"),
                    envelopeFrom(envelope),
                    envelopeTo(envelope),
                    parts.text,
                    parts.html != null,
                    headers,
                    attachments,
                    parts.error);
        });
    }

    /**
     * The HTML body, prepared for a sandboxed frame: links open in a new tab, and {@code cid:}
     * references point at {@code cid/<content-id>} next to the HTML URL.
     */
    public Optional<String> html(String id) throws IOException {
        return read(id, (message, file) -> {
            Parts parts = new Parts();
            collect(message, parts);
            return parts.html == null ? null : prepareHtml(parts.html);
        });
    }

    public Optional<Content> attachment(String id, int index) throws IOException {
        return read(id, (message, file) -> {
            Parts parts = new Parts();
            collect(message, parts);
            if (index < 0 || index >= parts.attachments.size()) {
                return null;
            }
            return content(parts.attachments.get(index), index);
        });
    }

    public Optional<Content> inlinePart(String id, String contentId) throws IOException {
        return read(id, (message, file) -> {
            Parts parts = new Parts();
            collect(message, parts);
            for (int i = 0; i < parts.attachments.size(); i++) {
                Part part = parts.attachments.get(i);
                if (contentId.equals(contentId(part))) {
                    return content(part, i);
                }
            }
            return null;
        });
    }

    /** The .eml file of a message, if it exists. */
    public Optional<Path> file(String id) {
        Path file = resolve(id);
        return file != null && Files.isRegularFile(file) ? Optional.of(file) : Optional.empty();
    }

    public boolean delete(String id) throws IOException {
        Path file = resolve(id);
        return file != null && Files.deleteIfExists(file);
    }

    public int deleteAll() throws IOException {
        int deleted = 0;
        for (MessageSummary message : list()) {
            if (delete(message.id())) {
                deleted++;
            }
        }
        return deleted;
    }

    static String prepareHtml(String html) {
        String result = CID_URL.matcher(html).replaceAll("cid/");
        String base = "<base target=\"_blank\">";
        Matcher head = HEAD_TAG.matcher(result);
        return head.find()
                ? result.substring(0, head.end()) + base + result.substring(head.end())
                : base + result;
    }

    private MessageSummary summary(Path file) throws IOException {
        InternetHeaders headers;
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
            headers = new InternetHeaders(in);
        } catch (MessagingException e) {
            headers = new InternetHeaders();
        }
        return new MessageSummary(
                idOf(file),
                Files.getLastModifiedTime(file).toInstant(),
                Files.size(file),
                String.join(", ", addresses(headers, "From")),
                addresses(headers, "To"),
                text(headers, "Subject"),
                envelopeFrom(headers),
                envelopeTo(headers));
    }

    @FunctionalInterface
    private interface MessageReader<T> {
        T read(MimeMessage message, Path file) throws IOException, MessagingException;
    }

    /** Parses a message and applies the reader; empty if the message or the result does not exist. */
    private <T> Optional<T> read(String id, MessageReader<T> reader) throws IOException {
        Path file = resolve(id);
        if (file == null) {
            return Optional.empty();
        }
        try (MessageFile in = new MessageFile(file)) {
            return Optional.ofNullable(reader.read(new MimeMessage(session, in), file));
        } catch (FileNotFoundException | NoSuchFileException e) {
            return Optional.empty();
        } catch (MessagingException e) {
            throw new IOException("Cannot parse message " + id + ": " + e.getMessage(), e);
        }
    }

    /**
     * A message file that is really closed when closed. A plain SharedFileInputStream stays open
     * as long as the streams the parsed message keeps for its parts, which are never closed, until
     * garbage collection; until then Windows cannot delete the message. The readers return data
     * that is read completely, so nothing needs the file afterwards.
     */
    private static final class MessageFile extends SharedFileInputStream {

        MessageFile(Path file) throws IOException {
            super(file.toFile());
        }

        @Override
        public void close() throws IOException {
            RandomAccessFile file = in; // the file all part streams share
            try {
                super.close();
            } finally {
                if (file != null) {
                    file.close();
                }
            }
        }
    }

    private Path resolve(String id) {
        return id != null && ID.matcher(id).matches() ? directory.resolve(id + SUFFIX) : null;
    }

    private static String idOf(Path file) {
        String name = file.getFileName().toString();
        if (!name.endsWith(SUFFIX)) {
            return null;
        }
        String id = name.substring(0, name.length() - SUFFIX.length());
        return ID.matcher(id).matches() ? id : null;
    }

    /** The body texts and the remaining parts of a message, in document order. */
    private static final class Parts {
        String text;
        String html;
        String error;
        final List<Part> attachments = new ArrayList<>();
    }

    private static void collect(Part part, Parts parts) throws MessagingException, IOException {
        if (part.isMimeType("multipart/*") && part.getContent() instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                collect(multipart.getBodyPart(i), parts);
            }
            return;
        }
        boolean attachment = Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition()) || part.getFileName() != null;
        if (!attachment && parts.text == null && part.isMimeType("text/plain")) {
            parts.text = readText(part);
        } else if (!attachment && parts.html == null && part.isMimeType("text/html")) {
            parts.html = readText(part);
        } else {
            parts.attachments.add(part);
        }
    }

    private static String readText(Part part) throws MessagingException, IOException {
        try {
            if (part.getContent() instanceof String text) {
                return text;
            }
        } catch (UnsupportedEncodingException e) {
            // unknown charset: fall through and read the bytes as UTF-8
        }
        try (InputStream in = part.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Content content(Part part, int index) throws MessagingException, IOException {
        try (InputStream in = part.getInputStream()) {
            return new Content(filename(part, index), contentType(part), in.readAllBytes());
        }
    }

    private static String filename(Part part, int index) throws MessagingException {
        String filename = part.getFileName();
        if (filename != null && !filename.isBlank()) {
            return filename;
        }
        return part.isMimeType("message/rfc822") ? "message-" + (index + 1) + ".eml" : "attachment-" + (index + 1);
    }

    private static String contentType(Part part) throws MessagingException {
        try {
            return new ContentType(part.getContentType()).getBaseType().toLowerCase(Locale.ROOT);
        } catch (MessagingException | RuntimeException e) {
            return "application/octet-stream";
        }
    }

    private static String contentId(Part part) throws MessagingException {
        String[] values = part.getHeader("Content-ID");
        if (values == null || values.length == 0) {
            return null;
        }
        return stripAngleBrackets(values[0].trim());
    }

    private static long decodedSize(Part part) {
        try (InputStream in = part.getInputStream()) {
            return in.transferTo(OutputStream.nullOutputStream());
        } catch (IOException | MessagingException e) {
            return -1;
        }
    }

    private static InternetHeaders headersOf(MimeMessage message) throws MessagingException {
        InternetHeaders headers = new InternetHeaders();
        for (Header header : Collections.list(message.getAllHeaders())) {
            headers.addHeader(header.getName(), header.getValue());
        }
        return headers;
    }

    private static String text(InternetHeaders headers, String name) {
        String value = headers.getHeader(name, null);
        if (value == null) {
            return null;
        }
        String unfolded = MimeUtility.unfold(value);
        try {
            return MimeUtility.decodeText(unfolded);
        } catch (UnsupportedEncodingException e) {
            return unfolded;
        }
    }

    private static List<String> addresses(InternetHeaders headers, String name) {
        String value = headers.getHeader(name, ",");
        if (value == null || value.isBlank()) {
            return List.of();
        }
        try {
            return Arrays.stream(InternetAddress.parseHeader(MimeUtility.unfold(value), false))
                    .map(MessageRepository::display)
                    .toList();
        } catch (AddressException e) {
            return List.of(text(headers, name));
        }
    }

    /** "Name &lt;address&gt;" with the name decoded and unquoted, or just the address. */
    private static String display(InternetAddress address) {
        String name = address.getPersonal();
        if (name == null || name.isBlank()) {
            return address.getAddress();
        }
        return name + " <" + address.getAddress() + ">";
    }

    private static String envelopeFrom(InternetHeaders headers) {
        String value = headers.getHeader("Return-Path", null);
        return value == null ? null : stripAngleBrackets(value.trim());
    }

    private static List<String> envelopeTo(InternetHeaders headers) {
        String[] values = headers.getHeader("X-Envelope-To");
        if (values == null) {
            return List.of();
        }
        return Arrays.stream(values).map(value -> stripAngleBrackets(value.trim())).toList();
    }

    private static String stripAngleBrackets(String value) {
        return value.startsWith("<") && value.endsWith(">") ? value.substring(1, value.length() - 1) : value;
    }
}
