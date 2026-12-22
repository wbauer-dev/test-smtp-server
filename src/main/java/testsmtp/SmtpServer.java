package testsmtp;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lightweight SMTP server for tests. It accepts every message, delivers nothing, and stores each
 * message as an .eml file in a directory.
 *
 * <pre>{@code
 * SmtpServer server = new SmtpServer(Paths.get("target/mails")).port(0);
 * server.start();
 * int port = server.getPort();
 * // ... send mail to localhost:port ...
 * server.close();
 * }</pre>
 */
public final class SmtpServer implements Closeable {

    public static final int DEFAULT_PORT = 2525;
    public static final long DEFAULT_MAX_MESSAGE_SIZE = 50L * 1024 * 1024;

    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final Path directory;
    private InetAddress bindAddress = InetAddress.getLoopbackAddress();
    private int port = DEFAULT_PORT;
    private boolean quiet;
    String hostname = "localhost";
    long maxMessageSize = DEFAULT_MAX_MESSAGE_SIZE;

    MailStore store;
    private ServerSocket serverSocket;
    private ExecutorService sessions;
    private Thread acceptor;
    private volatile boolean closed;
    private final Set<Socket> connections = ConcurrentHashMap.newKeySet();

    public SmtpServer(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory");
    }

    /** Port to listen on; 0 picks a free port (see {@link #getPort()}). Default: 2525. */
    public SmtpServer port(int port) {
        checkNotStarted();
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("Invalid port: " + port);
        }
        this.port = port;
        return this;
    }

    /** Address to listen on. Default: loopback only; use 0.0.0.0 for all interfaces. */
    public SmtpServer bindAddress(InetAddress bindAddress) {
        checkNotStarted();
        this.bindAddress = Objects.requireNonNull(bindAddress, "bindAddress");
        return this;
    }

    /** Name used in the greeting and in the Received header. Default: localhost. */
    public SmtpServer hostname(String hostname) {
        checkNotStarted();
        this.hostname = Objects.requireNonNull(hostname, "hostname");
        return this;
    }

    /** Largest accepted message in bytes; larger ones are rejected with 552. Default: 50 MiB. */
    public SmtpServer maxMessageSize(long bytes) {
        checkNotStarted();
        if (bytes <= 0) {
            throw new IllegalArgumentException("Invalid maximum message size: " + bytes);
        }
        this.maxMessageSize = bytes;
        return this;
    }

    /** Turns off logging to standard output. */
    public SmtpServer quiet(boolean quiet) {
        checkNotStarted();
        this.quiet = quiet;
        return this;
    }

    public synchronized void start() throws IOException {
        checkNotStarted();
        store = new MailStore(directory);
        ServerSocket socket = new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(bindAddress, port));
        } catch (IOException e) {
            socket.close();
            throw e;
        }
        serverSocket = socket;
        AtomicInteger threads = new AtomicInteger();
        sessions = Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task, "smtp-session-" + threads.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        acceptor = new Thread(this::acceptLoop, "smtp-acceptor");
        acceptor.start();
        log("Listening on " + bindAddress.getHostAddress() + ":" + getPort()
                + ", storing messages in " + directory.toAbsolutePath());
    }

    /** The port the server listens on; useful after {@code port(0)}. */
    public int getPort() {
        if (serverSocket == null) {
            throw new IllegalStateException("Server not started");
        }
        return serverSocket.getLocalPort();
    }

    public Path getDirectory() {
        return directory;
    }

    /** Stops listening and closes all open connections. */
    @Override
    public synchronized void close() {
        if (serverSocket == null || closed) {
            return;
        }
        closed = true;
        closeQuietly(serverSocket);
        sessions.shutdownNow();
        for (Socket socket : connections) {
            release(socket);
        }
        try {
            acceptor.join(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        log("Stopped");
    }

    private void acceptLoop() {
        while (!closed) {
            Socket socket;
            try {
                socket = serverSocket.accept();
            } catch (IOException e) {
                if (closed) {
                    return;
                }
                log("Accept failed: " + e.getMessage());
                try {
                    Thread.sleep(100);
                } catch (InterruptedException interrupted) {
                    return;
                }
                continue;
            }
            connections.add(socket);
            try {
                if (closed) {
                    throw new RejectedExecutionException();
                }
                sessions.execute(new SmtpSession(this, socket));
            } catch (RejectedExecutionException e) {
                release(socket);
            }
        }
    }

    void release(Socket socket) {
        connections.remove(socket);
        closeQuietly(socket);
    }

    void log(String message) {
        if (!quiet) {
            System.out.println(LocalDateTime.now().format(LOG_TIME) + " " + message);
        }
    }

    private void checkNotStarted() {
        if (serverSocket != null) {
            throw new IllegalStateException("Server already started");
        }
    }

    private static void closeQuietly(Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException ignored) {
            // closing anyway
        }
    }
}
