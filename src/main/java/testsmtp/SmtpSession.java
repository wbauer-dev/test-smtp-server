package testsmtp;

import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Handles one SMTP connection. Every sender and recipient is accepted. */
final class SmtpSession implements Runnable {

    private static final int MAX_COMMAND_LENGTH = 4096;
    private static final int MAX_LINE_BUFFER = Integer.MAX_VALUE - 8;
    private static final int MAX_RECIPIENTS = 1000;
    private static final int TIMEOUT_MILLIS = 5 * 60 * 1000;
    private static final byte[] CRLF = {'\r', '\n'};

    private final SmtpServer server;
    private final Socket socket;
    private final String remoteAddress;
    private LineReader in;
    private OutputStream out;

    private String helo;
    private boolean extended;
    private String sender;
    private final List<String> recipients = new ArrayList<>();

    SmtpSession(SmtpServer server, Socket socket) {
        this.server = server;
        this.socket = socket;
        this.remoteAddress = socket.getInetAddress().getHostAddress();
    }

    @Override
    public void run() {
        try {
            socket.setSoTimeout(TIMEOUT_MILLIS);
            in = new LineReader(socket.getInputStream());
            out = new BufferedOutputStream(socket.getOutputStream());
            try {
                reply("220 " + server.hostname + " ESMTP test SMTP server ready");
                while (in.next(MAX_COMMAND_LENGTH)) {
                    if (in.truncated()) {
                        reply("500 Line too long");
                    } else if (!handle(in.text())) {
                        break;
                    }
                }
            } catch (SocketTimeoutException e) {
                reply("421 " + server.hostname + " Timeout, closing connection");
            }
        } catch (IOException e) {
            // client went away; closing the socket below is all that is left to do
        } finally {
            server.release(socket);
        }
    }

    /** Executes one command line. Returns false when the connection should be closed. */
    private boolean handle(String line) throws IOException {
        int space = line.indexOf(' ');
        String verb = (space < 0 ? line : line.substring(0, space)).toUpperCase(Locale.ROOT);
        String arg = space < 0 ? "" : line.substring(space + 1).trim();
        switch (verb) {
            case "EHLO":
            case "HELO":
                hello(verb.equals("EHLO"), arg);
                break;
            case "MAIL":
                mail(arg);
                break;
            case "RCPT":
                rcpt(arg);
                break;
            case "DATA":
                data();
                break;
            case "RSET":
                resetTransaction();
                reply("250 OK");
                break;
            case "NOOP":
                reply("250 OK");
                break;
            case "VRFY":
                reply("252 Cannot verify user, but will accept message");
                break;
            case "AUTH":
                auth(arg);
                break;
            case "STARTTLS":
                reply("454 TLS not available");
                break;
            case "HELP":
                reply("214 Commands: HELO EHLO MAIL RCPT DATA RSET NOOP VRFY AUTH HELP QUIT");
                break;
            case "QUIT":
                reply("221 Bye");
                return false;
            case "":
                reply("500 Empty command");
                break;
            default:
                reply("502 Command not implemented");
        }
        return true;
    }

    private void hello(boolean ehlo, String domain) throws IOException {
        if (domain.isEmpty() || hasControlChars(domain)) {
            reply("501 Syntax: " + (ehlo ? "EHLO" : "HELO") + " <domain>");
            return;
        }
        helo = domain;
        extended = ehlo;
        resetTransaction();
        if (!ehlo) {
            reply("250 " + server.hostname);
            return;
        }
        reply("250-" + server.hostname + " Hello " + domain,
                "250-SIZE " + server.maxMessageSize,
                "250-8BITMIME",
                "250-SMTPUTF8",
                "250-PIPELINING",
                "250 AUTH PLAIN LOGIN");
    }

    private void mail(String arg) throws IOException {
        String[] path = parsePath(arg, "FROM:");
        if (path == null) {
            reply("501 Syntax: MAIL FROM:<address>");
        } else if (sender != null) {
            reply("503 Sender already specified");
        } else if (declaredSize(path[1]) > server.maxMessageSize) {
            reply("552 Message exceeds maximum size of " + server.maxMessageSize + " bytes");
        } else {
            sender = path[0];
            recipients.clear();
            reply("250 OK");
        }
    }

    private void rcpt(String arg) throws IOException {
        String[] path = parsePath(arg, "TO:");
        if (path == null || path[0].isEmpty()) {
            reply("501 Syntax: RCPT TO:<address>");
        } else if (sender == null) {
            reply("503 Need MAIL before RCPT");
        } else if (recipients.size() >= MAX_RECIPIENTS) {
            reply("452 Too many recipients");
        } else {
            recipients.add(path[0]);
            reply("250 OK");
        }
    }

    private void data() throws IOException {
        if (sender == null) {
            reply("503 Need MAIL command");
            return;
        }
        if (recipients.isEmpty()) {
            reply("503 Need RCPT command");
            return;
        }
        reply("354 End data with <CR><LF>.<CR><LF>");

        long maxSize = server.maxMessageSize;
        MailStore.Incoming message = null;
        IOException storeError = null;
        try {
            message = server.store.begin();
            writeTraceHeaders(message.out());
        } catch (IOException e) {
            storeError = e;
        }
        try {
            // Even when the message cannot be stored, all of it has to be read before replying.
            long size = 0;
            boolean tooLarge = false;
            while (true) {
                int limit = tooLarge ? 1 : (int) Math.min(Math.max(maxSize - size, 1), MAX_LINE_BUFFER);
                if (!in.next(limit)) {
                    throw new EOFException("Connection closed during DATA");
                }
                byte[] line = in.bytes();
                int length = in.length();
                if (length == 1 && line[0] == '.' && !in.truncated()) {
                    break;
                }
                if (tooLarge) {
                    continue;
                }
                int offset = length > 0 && line[0] == '.' ? 1 : 0; // undo dot-stuffing
                size += length - offset + 2;
                if (in.truncated() || size > maxSize) {
                    tooLarge = true;
                    continue;
                }
                if (storeError == null) {
                    try {
                        message.out().write(line, offset, length - offset);
                        message.out().write(CRLF);
                    } catch (IOException e) {
                        storeError = e;
                    }
                }
            }

            String stored = null;
            if (!tooLarge && storeError == null) {
                try {
                    stored = message.commit();
                } catch (IOException e) {
                    storeError = e;
                }
            }
            if (tooLarge) {
                reply("552 Message exceeds maximum size of " + maxSize + " bytes");
            } else if (stored == null) {
                server.log("Error storing message from " + remoteAddress + ": " + storeError);
                reply("451 Error storing message");
            } else {
                server.log("Stored " + stored + " from <" + sender + "> to " + recipients
                        + " (" + size + " bytes) [" + remoteAddress + "]");
                reply("250 OK: stored as " + stored);
            }
        } finally {
            if (message != null) {
                message.close();
            }
            resetTransaction();
        }
    }

    private void writeTraceHeaders(OutputStream target) throws IOException {
        StringBuilder headers = new StringBuilder();
        headers.append("Return-Path: <").append(sender).append(">\r\n");
        for (String recipient : recipients) {
            headers.append("X-Envelope-To: <").append(recipient).append(">\r\n");
        }
        headers.append("Received: from ").append(helo == null ? "unknown" : helo)
                .append(" ([").append(remoteAddress).append("])\r\n")
                .append("\tby ").append(server.hostname).append(" with ").append(extended ? "ESMTP" : "SMTP")
                .append(";\r\n")
                .append('\t').append(DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now()))
                .append("\r\n");
        target.write(headers.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Accepts any credentials for AUTH PLAIN and AUTH LOGIN. */
    private void auth(String arg) throws IOException {
        if (arg.isEmpty()) {
            reply("501 Syntax: AUTH mechanism");
            return;
        }
        String[] parts = arg.split(" ", 2);
        String mechanism = parts[0].toUpperCase(Locale.ROOT);
        boolean hasInitialResponse = parts.length > 1;
        if (mechanism.equals("PLAIN")) {
            if (!hasInitialResponse && !challenge("334 ")) {
                return;
            }
        } else if (mechanism.equals("LOGIN")) {
            if (!hasInitialResponse && !challenge("334 VXNlcm5hbWU6")) { // "Username:"
                return;
            }
            if (!challenge("334 UGFzc3dvcmQ6")) { // "Password:"
                return;
            }
        } else {
            reply("504 Unrecognized authentication type");
            return;
        }
        reply("235 Authentication successful");
    }

    /** Sends a SASL challenge and reads the answer. Returns false if the client cancelled. */
    private boolean challenge(String prompt) throws IOException {
        reply(prompt);
        if (!in.next(MAX_COMMAND_LENGTH)) {
            throw new EOFException("Connection closed during AUTH");
        }
        if (in.text().equals("*")) {
            reply("501 Authentication cancelled");
            return false;
        }
        return true;
    }

    private void resetTransaction() {
        sender = null;
        recipients.clear();
    }

    private void reply(String... lines) throws IOException {
        for (String line : lines) {
            out.write(line.getBytes(StandardCharsets.UTF_8));
            out.write(CRLF);
        }
        out.flush();
    }

    /** Parses {@code FROM:<address> params} or {@code TO:<address> params} into {address, params}. */
    private static String[] parsePath(String arg, String prefix) {
        if (!arg.regionMatches(true, 0, prefix, 0, prefix.length())) {
            return null;
        }
        String rest = arg.substring(prefix.length()).trim();
        String address;
        String params;
        if (rest.startsWith("<")) {
            int end = rest.indexOf('>');
            if (end < 0) {
                return null;
            }
            address = rest.substring(1, end);
            params = rest.substring(end + 1).trim();
        } else {
            int space = rest.indexOf(' ');
            address = space < 0 ? rest : rest.substring(0, space);
            params = space < 0 ? "" : rest.substring(space + 1).trim();
        }
        if (hasControlChars(address)) {
            return null;
        }
        return new String[] {address, params};
    }

    /** Returns the value of a SIZE= parameter, or -1 if there is none. */
    private static long declaredSize(String params) {
        for (String param : params.split(" ")) {
            if (param.regionMatches(true, 0, "SIZE=", 0, 5)) {
                try {
                    return Long.parseLong(param.substring(5));
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
        }
        return -1;
    }

    private static boolean hasControlChars(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return true;
            }
        }
        return false;
    }
}
