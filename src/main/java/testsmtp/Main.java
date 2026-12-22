package testsmtp;

import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/** Command line entry point. */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        SmtpServer server;
        try {
            server = parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            System.err.println();
            usage(System.err);
            System.exit(2);
            return;
        }
        if (server == null) {
            usage(System.out);
            return;
        }
        try {
            server.start();
        } catch (IOException e) {
            System.err.println("Cannot start server: " + e);
            System.exit(1);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(server::close, "smtp-shutdown"));
    }

    /** Returns the configured server, or null if help was requested. */
    private static SmtpServer parse(String[] args) {
        Path directory = Paths.get("mails");
        Integer port = null;
        InetAddress bindAddress = null;
        String hostname = null;
        Long maxSize = null;
        boolean quiet = false;

        for (int i = 0; i < args.length; i++) {
            String option = args[i];
            switch (option) {
                case "-d":
                case "--dir":
                    directory = Paths.get(value(args, ++i, option));
                    break;
                case "-p":
                case "--port":
                    port = parsePort(value(args, ++i, option));
                    break;
                case "-b":
                case "--bind":
                    bindAddress = parseAddress(value(args, ++i, option));
                    break;
                case "--hostname":
                    hostname = value(args, ++i, option);
                    break;
                case "--max-size":
                    maxSize = parseSize(value(args, ++i, option));
                    break;
                case "-q":
                case "--quiet":
                    quiet = true;
                    break;
                case "-h":
                case "--help":
                    return null;
                default:
                    throw new IllegalArgumentException("Unknown option: " + option);
            }
        }

        SmtpServer server = new SmtpServer(directory).quiet(quiet);
        if (port != null) {
            server.port(port);
        }
        if (bindAddress != null) {
            server.bindAddress(bindAddress);
        }
        if (hostname != null) {
            server.hostname(hostname);
        }
        if (maxSize != null) {
            server.maxMessageSize(maxSize);
        }
        return server;
    }

    private static String value(String[] args, int index, String option) {
        if (index >= args.length) {
            throw new IllegalArgumentException("Missing value for " + option);
        }
        return args[index];
    }

    private static int parsePort(String value) {
        try {
            int port = Integer.parseInt(value);
            if (port >= 0 && port <= 65535) {
                return port;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new IllegalArgumentException("Invalid port: " + value);
    }

    private static InetAddress parseAddress(String value) {
        try {
            return InetAddress.getByName(value);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("Unknown bind address: " + value);
        }
    }

    /** Parses a byte count with an optional K, M or G suffix. */
    static long parseSize(String value) {
        String number = value.trim().toUpperCase(Locale.ROOT);
        long factor = 1;
        if (number.endsWith("K")) {
            factor = 1024L;
        } else if (number.endsWith("M")) {
            factor = 1024L * 1024;
        } else if (number.endsWith("G")) {
            factor = 1024L * 1024 * 1024;
        }
        if (factor != 1) {
            number = number.substring(0, number.length() - 1);
        }
        try {
            long size = Long.parseLong(number);
            if (size > 0) {
                return size * factor;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new IllegalArgumentException("Invalid size: " + value);
    }

    private static void usage(PrintStream out) {
        out.println("Usage: java -jar test-smtp-server.jar [options]");
        out.println();
        out.println("Accepts every message and stores it as an .eml file.");
        out.println();
        out.println("  -d, --dir <path>        directory for received messages (default: mails)");
        out.println("  -p, --port <port>       port to listen on (default: 2525)");
        out.println("  -b, --bind <address>    address to listen on (default: loopback;");
        out.println("                          use 0.0.0.0 for all interfaces)");
        out.println("      --hostname <name>   name used in greeting and Received header (default: localhost)");
        out.println("      --max-size <size>   maximum message size, e.g. 500K or 10M (default: 50M)");
        out.println("  -q, --quiet             do not log received messages");
        out.println("  -h, --help              show this help");
    }
}
