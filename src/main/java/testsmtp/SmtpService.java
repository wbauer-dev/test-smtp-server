package testsmtp;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Path;
import testsmtp.events.ServerEvents;
import testsmtp.smtp.SmtpServer;

/**
 * Owns the SMTP server, so the web UI can stop it, start it again and move it to another port.
 * An {@link SmtpServer} runs only once, so every start creates a new one.
 */
public class SmtpService implements Closeable {

    /** @param port the port the server listens on, or will listen on when started */
    public record Status(boolean running, int port, String bindAddress) {
    }

    /** The server could not listen on the requested port, e.g. because another program uses it. */
    public static class PortUnavailableException extends RuntimeException {
        PortUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final SmtpProperties properties;
    private final InetAddress bindAddress;
    private final ServerEvents events;
    private SmtpServer server;
    private int port;

    SmtpService(SmtpProperties properties, ServerEvents events) throws UnknownHostException {
        this.properties = properties;
        this.bindAddress = InetAddress.getByName(properties.bindAddress());
        this.events = events;
        this.port = properties.port();
    }

    public synchronized Status status() {
        return new Status(server != null, port, bindAddress.getHostAddress());
    }

    /** Starts the server, unless it is running already. */
    public synchronized void start() {
        if (server != null) {
            return;
        }
        server = startServer(port);
        port = server.getPort();
        events.smtpChanged();
    }

    /** Stops the server, unless it is stopped already. Open SMTP connections are closed. */
    public synchronized void stop() {
        if (server == null) {
            return;
        }
        server.close();
        server = null;
        events.smtpChanged();
    }

    /**
     * Sets the port. A running server moves to it: the new port is opened before the old one is
     * closed, so if the new port is not available the server keeps running where it was.
     */
    public synchronized void setPort(int newPort) {
        if (newPort < 0 || newPort > 65535) {
            throw new IllegalArgumentException("Port must be between 1 and 65535");
        }
        if (newPort == port) {
            return;
        }
        if (server != null) {
            SmtpServer replacement = startServer(newPort);
            server.close();
            server = replacement;
            port = replacement.getPort();
        } else {
            port = newPort;
        }
        events.smtpChanged();
    }

    @Override
    public void close() {
        stop();
    }

    private SmtpServer startServer(int port) {
        SmtpServer candidate = new SmtpServer(Path.of(properties.directory()))
                .port(port)
                .bindAddress(bindAddress)
                .hostname(properties.hostname())
                .maxMessageSize(properties.maxMessageSize().toBytes())
                .onMessageStored(fileName -> events.messagesChanged());
        try {
            candidate.start();
            return candidate;
        } catch (IOException e) {
            throw new PortUnavailableException("Port " + port + " is not available: " + e.getMessage(), e);
        }
    }
}
