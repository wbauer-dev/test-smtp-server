package testsmtp.messages;

import java.time.Instant;
import java.util.List;

/**
 * A stored message as shown in the message list.
 *
 * @param envelopeFrom the SMTP sender (MAIL FROM)
 * @param envelopeTo the SMTP recipients (RCPT TO), including Bcc recipients
 */
public record MessageSummary(
        String id,
        Instant received,
        long size,
        String from,
        List<String> to,
        String subject,
        String envelopeFrom,
        List<String> envelopeTo) {
}
