package testsmtp.smtp;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Stores each message in its own .eml file. A message is written to a hidden temp file first
 * and renamed when complete, so a finished .eml file never appears half-written.
 */
final class MailStore {

    private static final DateTimeFormatter NAME_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private final Path directory;
    private final AtomicLong counter = new AtomicLong();

    MailStore(Path directory) throws IOException {
        this.directory = Files.createDirectories(directory);
    }

    Incoming begin() throws IOException {
        String name = LocalDateTime.now().format(NAME_FORMAT)
                + String.format(Locale.ROOT, "-%04d.eml", counter.incrementAndGet());
        return new Incoming(name);
    }

    /** A message being received. Closing it without {@link #commit()} discards it. */
    final class Incoming implements Closeable {

        private final Path target;
        private final Path temp;
        private final OutputStream out;
        private boolean committed;

        private Incoming(String name) throws IOException {
            target = directory.resolve(name);
            temp = directory.resolve("." + name + ".tmp");
            out = new BufferedOutputStream(
                    Files.newOutputStream(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE));
        }

        OutputStream out() {
            return out;
        }

        /** Finishes the message and returns its file name. */
        String commit() throws IOException {
            out.close();
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
            committed = true;
            return target.getFileName().toString();
        }

        @Override
        public void close() {
            if (committed) {
                return;
            }
            try {
                out.close();
            } catch (IOException ignored) {
                // discarding anyway
            }
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // nothing more we can do
            }
        }
    }
}
