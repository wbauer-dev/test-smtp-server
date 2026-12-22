package testsmtp;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * SMTP settings, e.g. {@code --smtp.port=2526} or {@code SMTP_DIRECTORY=/data/mails}.
 *
 * @param port port to listen on; 0 picks a free port
 * @param bindAddress address to listen on; 0.0.0.0 for all interfaces
 * @param hostname name used in the greeting and in the Received header
 * @param maxMessageSize larger messages are rejected
 * @param directory where received messages are stored as .eml files
 */
@ConfigurationProperties("smtp")
public record SmtpProperties(
        @DefaultValue("2525") int port,
        @DefaultValue("127.0.0.1") String bindAddress,
        @DefaultValue("localhost") String hostname,
        @DefaultValue("50MB") DataSize maxMessageSize,
        @DefaultValue("mails") String directory) {
}
