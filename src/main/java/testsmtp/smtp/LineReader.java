package testsmtp.smtp;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Reads lines terminated by CRLF (or a bare LF) as raw bytes, so 8-bit message content
 * passes through unchanged.
 */
final class LineReader {

    private final InputStream in;
    private final byte[] readBuffer = new byte[8192];
    private int readPos;
    private int readLimit;

    private byte[] line = new byte[256];
    private int length;
    private boolean truncated;

    LineReader(InputStream in) {
        this.in = in;
    }

    /**
     * Reads the next line, without its line ending. Bytes beyond {@code maxLength} are dropped
     * and {@link #truncated()} reports it. Returns false if the stream ends before a complete line.
     */
    boolean next(int maxLength) throws IOException {
        length = 0;
        truncated = false;
        boolean pendingCr = false;
        while (true) {
            if (readPos == readLimit) {
                readLimit = in.read(readBuffer);
                readPos = 0;
                if (readLimit <= 0) {
                    readLimit = 0;
                    return false;
                }
            }
            byte b = readBuffer[readPos++];
            if (b == '\n') {
                return true;
            }
            if (pendingCr) {
                append((byte) '\r', maxLength);
            }
            pendingCr = b == '\r';
            if (!pendingCr) {
                append(b, maxLength);
            }
        }
    }

    private void append(byte b, int maxLength) {
        if (length >= maxLength) {
            truncated = true;
            return;
        }
        if (length == line.length) {
            line = Arrays.copyOf(line, (int) Math.min(maxLength, line.length * 2L));
        }
        line[length++] = b;
    }

    /** The current line's bytes; only the first {@link #length()} are valid. */
    byte[] bytes() {
        return line;
    }

    int length() {
        return length;
    }

    boolean truncated() {
        return truncated;
    }

    String text() {
        return new String(line, 0, length, StandardCharsets.UTF_8);
    }
}
