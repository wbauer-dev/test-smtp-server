# test-smtp-server

[![Build](https://github.com/wbauer-dev/test-smtp-server/actions/workflows/build.yml/badge.svg)](https://github.com/wbauer-dev/test-smtp-server/actions/workflows/build.yml)

An SMTP server for testing. It accepts every message, delivers nothing, stores each message as
an `.eml` file, and shows the messages in a web UI. One runnable jar, Java 21 or newer.

- SMTP on port **2525**, web UI on **http://localhost:8025**
- New mail appears in the UI right away, no reload needed
- HTML, plain text, headers and raw source of each message; attachments and inline images
- Envelope sender and recipients are kept, so Bcc recipients are visible too
- Start and stop the SMTP server, or move it to another port, from the web UI
- HTML mails run in a sandbox: their scripts never execute, links open in a new tab

## Download

No build needed: download `test-smtp-server.zip`, unzip it and run
`java -jar test-smtp-server.jar` (Java 21 or newer). No GitHub account required.

- Newest version: https://github.com/wbauer-dev/test-smtp-server/releases/latest/download/test-smtp-server.zip
- Newest build of `main`: https://github.com/wbauer-dev/test-smtp-server/releases/download/latest-main/test-smtp-server.zip

All versions are on the [releases page](https://github.com/wbauer-dev/test-smtp-server/releases).

## Build and run

```sh
mvn package
java -jar target/test-smtp-server.jar
```

Then send mail to `localhost:2525` and open http://localhost:8025. For example with curl:

```sh
printf 'Subject: test\r\n\r\nHello\r\n' | \
  curl smtp://localhost:2525 --mail-from a@example.com --mail-rcpt b@example.com -T -
```

`target/test-smtp-server.jar` is self-contained: backend, dependencies and web UI in one file.

## Configuration

Spring Boot properties, given as `--name=value` arguments, environment variables
(`SMTP_PORT=2526`) or in an `application.properties` next to the jar.

| Property                 | Default     | Description                                           |
|--------------------------|-------------|-------------------------------------------------------|
| `smtp.port`              | `2525`      | SMTP port; `0` picks a free one                       |
| `smtp.bind-address`      | `127.0.0.1` | Address the SMTP server listens on                    |
| `smtp.hostname`          | `localhost` | Name in the SMTP greeting and `Received` header       |
| `smtp.max-message-size`  | `50MB`      | Larger messages are rejected with `552`               |
| `smtp.directory`         | `mails`     | Where messages are stored (created if missing)        |
| `server.port`            | `8025`      | Port of the web UI and REST API                       |
| `server.address`         | `127.0.0.1` | Address the web UI listens on                         |

The SMTP server can also be stopped, started and moved to another port in the web UI. Those
changes last until the application stops; on the next start the configured port applies again.

Both servers listen on loopback only by default. In a container, or when clients connect from
other hosts, pass `--smtp.bind-address=0.0.0.0 --server.address=0.0.0.0`. There is no
authentication on the web UI, so only do that on networks you trust.

## Stored messages

Each message becomes one file named `yyyyMMdd-HHmmss-SSS-NNNN.eml`, so sorting by name gives
arrival order. A file is written under a hidden temp name and renamed when complete, so a
visible `.eml` file is never half-written. Messages already in the directory show up in the UI,
and deleting a message in the UI deletes its file.

The server adds these headers at the top, so the envelope is kept:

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

## REST API

| Request                                        | Result                                         |
|------------------------------------------------|------------------------------------------------|
| `GET /api/messages`                            | All messages, newest first                     |
| `GET /api/messages/{id}`                       | Parsed message: headers, text, attachments     |
| `GET /api/messages/{id}/html`                  | HTML body, sandboxed                           |
| `GET /api/messages/{id}/raw`                   | The `.eml` file                                |
| `GET /api/messages/{id}/attachments/{index}`   | One attachment                                 |
| `DELETE /api/messages/{id}`, `DELETE /api/messages` | Delete one or all messages                |
| `GET /api/smtp`                                | SMTP status: `running`, `port`, `bindAddress`  |
| `PUT /api/smtp` with `{"running": false}` or `{"port": 2526}` | Stop, start or move the SMTP server (JSON body; `409` if the port is taken) |
| `GET /api/events`                              | Server-sent events: `messages` when messages change, `smtp` when the SMTP server does |

Tests can use the API to wait for and inspect mail their code sent.

## Embedding the SMTP server in tests

The SMTP server is a plain class without Spring, usable on its own:

```java
SmtpServer server = new SmtpServer(Path.of("target/mails")).port(0);
server.start();
int port = server.getPort();   // free port chosen by port(0)
// ... send mail to localhost:port, then read the .eml files ...
server.close();
```

## Development

The backend is a Spring Boot app in `src/`; the UI is an Angular app in `frontend/`.
`mvn package` builds both: it downloads its own Node.js, builds and tests the frontend, and
puts it into the jar. Skip the frontend with `-Dskip.npm -Dskip.installnodenpm`.

To work on the UI with live reload, start the backend, then the Angular dev server, which
forwards `/api` to port 8025:

```sh
java -jar target/test-smtp-server.jar
cd frontend && npm install && npm start     # http://localhost:4200
```

### Releasing

CI publishes `test-smtp-server.zip` (the jar, this README and the license) in three places:

- every build, as a build artifact on its run page (downloading needs a GitHub login);
- every push to `main`, in the pre-release `latest-main`, replacing the previous build;
- every version tag, as a release of its own:

```sh
git tag v2.0.0 && git push origin v2.0.0
```

The tag sets the version of the build: `v2.0.0` builds version `2.0.0`, shown in the startup
log. A tag with a suffix, such as `v2.1.0-rc1`, becomes a pre-release. Other builds use the
version in `pom.xml` (`2.0.0-SNAPSHOT`).

## License

MIT, see [LICENSE](LICENSE).
