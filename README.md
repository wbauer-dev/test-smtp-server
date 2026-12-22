# test-smtp-server

[![Build](https://github.com/wbauer-dev/test-smtp-server/actions/workflows/build.yml/badge.svg)](https://github.com/wbauer-dev/test-smtp-server/actions/workflows/build.yml)

A lightweight SMTP server for testing. It accepts every message, delivers nothing, and stores
each message as an `.eml` file in a directory. No dependencies; runs on Java 11 or newer.

## Build

```sh
mvn package
```

This produces `target/test-smtp-server.jar`.

## Run

```sh
java -jar target/test-smtp-server.jar --dir mails --port 2525
```

| Option                  | Default     | Description                                          |
|-------------------------|-------------|------------------------------------------------------|
| `-d`, `--dir <path>`    | `mails`     | Directory for received messages (created if missing) |
| `-p`, `--port <port>`   | `2525`      | Port to listen on                                    |
| `-b`, `--bind <addr>`   | loopback    | Address to listen on; `0.0.0.0` for all interfaces   |
| `--hostname <name>`     | `localhost` | Name in the greeting and `Received` header           |
| `--max-size <size>`     | `50M`       | Larger messages are rejected with `552`              |
| `-q`, `--quiet`         |             | Do not log received messages                         |

By default the server listens on loopback only. Pass `--bind 0.0.0.0` when clients
connect from other hosts or containers.

Send a test message with curl:

```sh
printf 'Subject: test\r\n\r\nHello\r\n' | \
  curl smtp://localhost:2525 --mail-from a@example.com --mail-rcpt b@example.com -T -
```

## Stored messages

Each message becomes one file named `yyyyMMdd-HHmmss-SSS-NNNN.eml`, so sorting by name gives
arrival order. A file is written under a hidden temp name and renamed when complete, so a
visible `.eml` file is never half-written.

The server adds these headers at the top, so the envelope is kept (including Bcc
recipients, which do not appear in the message headers):

```
Return-Path: <sender@example.com>
X-Envelope-To: <recipient1@example.com>
X-Envelope-To: <recipient2@example.com>
Received: from client-helo ([127.0.0.1])
	by localhost with ESMTP;
	Tue, 22 Dec 2026 10:47:29 +0100
```

The rest of the message is stored as received, with line endings normalized to CRLF and
8-bit content unchanged.

## SMTP support

- Commands: `EHLO`, `HELO`, `MAIL`, `RCPT`, `DATA`, `RSET`, `NOOP`, `VRFY`, `HELP`, `QUIT`
- Extensions: `SIZE`, `8BITMIME`, `SMTPUTF8`, `PIPELINING`
- `AUTH PLAIN` and `AUTH LOGIN`: any user name and password are accepted
- No TLS: `STARTTLS` is answered with `454`. Configure clients for plain SMTP.

## Embedding in tests

```java
SmtpServer server = new SmtpServer(Paths.get("target/mails")).port(0).quiet(true);
server.start();
int port = server.getPort();   // free port chosen by port(0)
// ... send mail to localhost:port, then read the .eml files ...
server.close();
```

## License

MIT, see [LICENSE](LICENSE).
