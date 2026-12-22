package testsmtp.messages;

import java.time.Instant;
import java.util.List;

/**
 * A parsed message. The HTML body is served separately, see {@link MessageRepository#html}.
 *
 * @param text the first text/plain body, or null
 * @param hasHtml whether the message has a text/html body
 * @param headers the message headers in order, unfolded but not decoded
 * @param attachments all parts that are neither the text nor the HTML body, inline images included
 * @param parseError set if the MIME structure could not be read completely
 */
public record MessageDetail(
        String id,
        Instant received,
        long size,
        String from,
        List<String> to,
        List<String> cc,
        List<String> replyTo,
        String subject,
        String date,
        String envelopeFrom,
        List<String> envelopeTo,
        String text,
        boolean hasHtml,
        List<Header> headers,
        List<Attachment> attachments,
        String parseError) {

    public record Header(String name, String value) {
    }

    /**
     * @param index position among the message's attachments, used in download URLs
     * @param size decoded size in bytes
     * @param contentId the Content-ID without angle brackets, or null
     */
    public record Attachment(int index, String filename, String contentType, long size, String contentId) {
    }
}
