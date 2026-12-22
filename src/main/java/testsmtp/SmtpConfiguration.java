package testsmtp;

import java.net.UnknownHostException;
import java.nio.file.Path;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import testsmtp.events.ServerEvents;
import testsmtp.messages.MessageRepository;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SmtpProperties.class)
class SmtpConfiguration {

    /** Started with the application; the web UI can stop and restart it. */
    @Bean(initMethod = "start", destroyMethod = "close")
    SmtpService smtpService(SmtpProperties properties, ServerEvents events) throws UnknownHostException {
        return new SmtpService(properties, events);
    }

    @Bean
    MessageRepository messageRepository(SmtpProperties properties) {
        return new MessageRepository(Path.of(properties.directory()));
    }
}
