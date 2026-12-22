package testsmtp;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Path;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import testsmtp.messages.MessageEvents;
import testsmtp.messages.MessageRepository;
import testsmtp.smtp.SmtpServer;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SmtpProperties.class)
class SmtpConfiguration {

    @Bean(initMethod = "start", destroyMethod = "close")
    SmtpServer smtpServer(SmtpProperties properties, MessageEvents events) throws UnknownHostException {
        return new SmtpServer(Path.of(properties.directory()))
                .port(properties.port())
                .bindAddress(InetAddress.getByName(properties.bindAddress()))
                .hostname(properties.hostname())
                .maxMessageSize(properties.maxMessageSize().toBytes())
                .onMessageStored(fileName -> events.changed());
    }

    @Bean
    MessageRepository messageRepository(SmtpServer smtpServer) {
        return new MessageRepository(smtpServer.getDirectory());
    }
}
