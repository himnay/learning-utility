# <span style="color:hsl(84,80%,58%)">learning-utility</span>

<img src="image/spring-logo.png" alt="Spring" width="70"/>

Three small REST APIs in one Spring Boot application. Each shows one thing you might need in a larger
system:

<img src="images/tables/README/learning-utility.webp" width="700" alt="Table: Learning-utility (com.learning.qr, com.learning.totp, com.learning.notification)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Learning-utility -->
| Package                    | What it does                                                         | Built on                                                          |
|----------------------------|----------------------------------------------------------------------|-------------------------------------------------------------------|
| `com.learning.qr`          | turns text into a QR code, and reads the text back from a picture    | [ZXing](https://github.com/zxing/zxing)                           |
| `com.learning.totp`        | the server side of an authenticator app: 6-digit codes for a login   | [`dev.samstevens.totp`](https://github.com/samdjstevens/java-totp), Postgres |
| `com.learning.notification` | sends a push notification to an iPhone                              | [Pushy](https://github.com/jchambers/pushy)                       |

</details>

The three don't call each other. They share only the application around them: security, error handling
and configuration.

<img src="images/diagrams/readme-01-learning-utility.jpg" width="864" alt="learning-utility">

---

<a id="table-of-contents"></a>
## <a name="h-00-table-of-contents"><img src="images/icons/heading/README/00-table-of-contents.svg" height="36" align="middle" alt="Table of contents"></a>

1. 🚀 [Running it](#running)
2. 💡 [QR codes](#qr-codes)
3. 🔐 [How TOTP works](#how-totp-works)
4. 🏗️ [TOTP in this project](#totp-in-this-project)
5. 📱 [Push notifications](#push-notifications)
6. ⚠️ [Errors](#error-handling)
7. 📚 [Reference](#reference)
8. 🛡️ [What a production system needs on top](#what-a-production-system-needs-on-top)

---

<a id="running"></a>
## 1. 🚀 <a name="h-01-running-it"><img src="images/icons/heading/README/01-running-it.svg" height="36" align="middle" alt="Running it"></a>

You need Java 27, Maven and Docker.

```bash
mvn spring-boot:run
```

The database is the PostgreSQL 19 installed on the machine itself: `localhost:5432`, database `postgres`, user and password `admin`. All my projects share it, and the tables of this one are in the schema `utility`. On a new machine, [install PostgreSQL](https://www.postgresql.org/download/) and create the user with `sudo -u postgres psql -c "create role admin superuser login password 'admin'"`.

The application listens on port 8095. [Swagger UI](http://localhost:8095/swagger-ui.html) lists every
endpoint, and `insomnia-collection.json` holds the same calls for Insomnia. Both `/qr` and `/totp` work
at once. `/notifications` answers `503` until you give it an Apple signing key
([section 5](#push-notifications)).

`mvn test` runs the tests. They start their own Postgres in Docker, so the one above isn't needed.

<a id="logs-in-splunk"></a>
### <span style="color:hsl(100,80%,45%)">Logs in Splunk</span>

The application writes its log to the console as text, and as JSON to `logs/learning-utility.log`. Splunk can collect this file and make it searchable. The code doesn't know about Splunk.

Splunk starts only when you accept its [General Terms](https://www.splunk.com/en_us/legal/splunk-general-terms.html). If you do, copy `.env.example` to `.env` and remove the `#` before the two settings. Then:

```bash
docker compose up -d splunk        # the first start takes a minute or two
docker compose rm -sfv splunk      # stop it and delete what it has collected
```

Open http://localhost:8000 (`admin` / `observability`), choose "Search & Reporting" and search for `index=services`. `index=services level=ERROR` shows only the errors.

Splunk reads the folder `logs` of this repo. Start the application in the main folder of the repo, or set `LOG_DIR`. All `learning-*` projects use port 8000 for Splunk, so run it for one project at a time. [learning-observability](https://github.com/himnay/learning-observability#9-logs-in-splunk) explains how it works, and how it is done in production.

---

<a id="qr-codes"></a>
## 2. 💡 <a name="h-02-qr-codes"><img src="images/icons/heading/README/02-qr-codes.svg" height="36" align="middle" alt="QR codes"></a>

A QR code is a grid of black and white squares that stores text so that a camera can read it. The large
squares in three corners tell the scanner where the code is and which way is up. The rest holds the data,
plus extra bytes for error correction: a scanner can recover the text even when some of the squares are
dirty or covered.

<p align="center"><img src="image/qr-code-structure.png" alt="Anatomy of a QR code: position (finder), alignment and timing patterns, format and version information, the data area and the quiet zone" width="640"/></p>
<p align="center"><sub>The regions of a QR code. Diagram: <a href="https://commons.wikimedia.org/wiki/File:QR_Code_Structure_Example_3.svg">QR Code Structure Example 3</a> by Bobmath, CC BY-SA 3.0.</sub></p>

### <span style="color:hsl(347,80%,58%)">Text to picture</span>

```bash
curl -s -G http://localhost:8095/qr/generate \
  --data-urlencode "text=Grüße aus 東京" -d size=300 -o qr.png
```

[`QrCodeService`](src/main/java/com/learning/qr/service/QrCodeService.java) lets ZXing compute the grid and
writes it as a PNG. Three details matter:

- **Characters.** By default ZXing uses ISO-8859-1, which knows only Western European letters, and turns
  everything else into `?` without an error. The service asks for UTF-8.
- **Length.** The largest QR code holds just under 3,000 bytes, or about 7,000 characters if they are all
  digits. Longer text gives `400`.
- **Size.** `size` is the width in pixels, from 100 to 1000, and 250 if you leave it out. If the text needs
  a finer grid than that, the picture comes out larger than asked, because a square can't be smaller than
  one pixel.

### <span style="color:hsl(124,80%,58%)">Picture to text</span>

```bash
curl -s http://localhost:8095/qr/scan -F "file=@qr.png"
```

```json
{ "text": "Grüße aus 東京", "format": "QR_CODE" }
```

The file must be a PNG or a JPEG. ZXing turns the picture into pure black and white, looks for the corner
squares and reads the grid. Any other file, or a picture without a QR code, gives `400`.

Uploads need two limits. The first is the file size: 10 MB. The second is the number of pixels: 25 million.
It is needed because an image file is compressed: a PNG of 50 KB can describe a picture of 20,000 × 20,000
pixels, which needs hundreds of megabytes of memory once unpacked. The service therefore reads only the
width and height from the file header first, and refuses the picture if it is too large.

Width and height are enough to judge a PNG or a JPEG. Java can also read TIFF and BMP, but those files hold more
numbers that its readers trust, such as the size of a tile, so a TIFF of 1 KB can ask for gigabytes. That is why
the service refuses every other format.

---

<a id="how-totp-works"></a>
<a id="deep-dive-how-totp-actually-works"></a>
## 3. 🔐 <a name="h-03-how-totp-works"><img src="images/icons/heading/README/03-how-totp-works.svg" height="36" align="middle" alt="How TOTP works"></a>

A password can be stolen without its owner noticing. A second factor asks for proof that you also have your
phone. TOTP (Time-based One-Time Password, [RFC 6238](https://datatracker.ietf.org/doc/html/rfc6238)) is the
method behind the 6-digit codes in Google Authenticator, Authy and similar apps.

**The idea:** phone and server know the same secret and the same time. Each computes a short code from the
two. If the codes are equal, the phone must hold the secret. The two never have to talk to each other, so
the phone can be offline.

<img src="images/diagrams/readme-02-how-totp-works.jpg" width="478" alt="How TOTP works">

1. **The secret** is a random value, written in Base32 so that a person can type it if scanning fails.
2. **The step** is the number of 30-second periods since 1970.
3. **HMAC-SHA1** mixes secret and step. Nobody can compute the secret, or the next code, from a code they
   have seen. SHA-1 is considered broken for signatures because two inputs with the same hash can be found.
   That doesn't help against an HMAC, and SHA-1 is what every authenticator app supports.
4. **Shortening** makes the result fit for typing. The last 4 bits of the 20 bytes say where to read
   4 bytes. The first bit of those is dropped, so that the number is never negative, and the last 6 digits
   are the code. Zeros in front are kept.

Steps 3 and 4 are an older standard, HOTP ([RFC 4226](https://datatracker.ietf.org/doc/html/rfc4226)), which
counts uses instead of time.

### <span style="color:hsl(52,80%,50%)">Handing over the secret</span>

The phone gets the secret once, at enrollment, usually from a QR code. The text in it is an address in the
[Key URI format](https://github.com/google/google-authenticator/wiki/Key-Uri-Format), which Google
Authenticator introduced and other apps adopted:

```
otpauth://totp/alice%40example.com?secret=UP3SOYNJ2RRTMCMYXE2H3W36EVWNXZ34&issuer=learning-utility&algorithm=SHA1&digits=6&period=30
```

The account name and `issuer` are what the app shows in its list. The rest are the values both sides must
agree on. This one is an example with a made-up account:

<img src="image/totp-otpauth-qr.png" alt="An enrollment QR code for a made-up account" width="160"/>

### <span style="color:hsl(189,80%,58%)">Clocks that don't quite agree</span>

The two clocks are never exactly equal, and typing takes time. A server therefore also accepts the code of
the step before and the step after. That makes each code valid for 90 seconds, of which the phone shows it
for the middle 30. A code read from the phone can still be used for the next 30 to 60 seconds.

A wider window would be more forgiving, but it would also give someone who saw the code more time to use it.

---

<a id="totp-in-this-project"></a>
<a id="how-this-repo-implements-totp"></a>
## 4. 🏗️ <a name="h-04-totp-in-this-project"><img src="images/icons/heading/README/04-totp-in-this-project.svg" height="36" align="middle" alt="TOTP in this project"></a>

The library does the calculation. This project adds what a server has to do around it: keep the secret safe,
let each code work only once, and stop guessing.
[`TotpService`](src/main/java/com/learning/totp/service/TotpService.java) holds the whole flow.

Every call needs HTTP Basic login: `admin` / `local-dev-only-change-me`, unless you set other values
([section 7](#configuration-reference)).

### <span style="color:hsl(242,80%,58%)">Enrolling a phone</span>

<img src="images/diagrams/readme-03-enrolling-a-phone.jpg" width="953" alt="Enrolling a phone">

```bash
curl -s -u admin:local-dev-only-change-me http://localhost:8095/totp/generate \
  -H "Content-Type: application/json" -d '{"accountName": "alice@example.com"}'
curl -s -u admin:local-dev-only-change-me \
  http://localhost:8095/totp/alice@example.com/qrcode -o enroll.png
```

- **A second call replaces the secret.** The phone that was enrolled before stops working. That is what
  "set up my authenticator again" means, but it also means the call must be protected.
- **The answer contains the current code** so that you can try the next step without a phone. A real server
  never sends it.
- **The secret is stored encrypted.** Unlike a password it can't be stored as a hash, because the server
  needs the original to compute codes.
  [`TotpSecretCipher`](src/main/java/com/learning/totp/crypto/TotpSecretCipher.java) uses AES-256-GCM with a
  key from the configuration, so a copy of the database alone is useless.

### <span style="color:hsl(19,80%,58%)">Checking a code</span>

```bash
curl -s -u admin:local-dev-only-change-me http://localhost:8095/totp/verify \
  -H "Content-Type: application/json" -d '{"accountName": "alice@example.com", "code": "973465"}'
```

```json
{ "valid": true }
```

<img src="images/diagrams/readme-04-checking-a-code.jpg" width="1000" alt="Checking a code">

A wrong code is a normal answer, `valid: false`, and not an error. Two rules deserve a closer look.

**Each code works once.** A code stays valid for 90 seconds, long enough for someone who saw it to use it as
well. So the server remembers the step of the last accepted code in `last_used_step`, and accepts only newer
ones:

```sql
UPDATE totp_seed SET last_used_step = ?
WHERE account_name = ? AND (last_used_step IS NULL OR last_used_step < ?)
```

Check and change are one statement. If the same code arrives twice at the same moment, Postgres lets one
request update the row, and the other finds nothing left to update.

**Five attempts in five minutes.** A code has only a million possible values, so a program could simply try
them. [`TotpVerifyRateLimiter`](src/main/java/com/learning/totp/service/TotpVerifyRateLimiter.java) keeps the
times of each account's recent attempts, and a correct code clears them. It counts an attempt *before* the
code is checked. If it counted failures afterwards, a hundred guesses sent at the same moment would all pass
the check before the first failure was recorded.

The price is that anyone who can call the endpoint can also lock an account by sending wrong codes. The lock ends
by itself after five minutes, because refused attempts aren't counted, but someone who keeps sending wrong codes
can renew it.

---

<a id="push-notifications"></a>
<a id="the-notification-module-what-it-really-is"></a>
## 5. 📱 <a name="h-05-push-notifications"><img src="images/icons/heading/README/05-push-notifications.svg" height="36" align="middle" alt="Push notifications"></a>

An app on an iPhone can't be called from outside. Your server hands the message to Apple's service, APNs, and
Apple delivers it. The app registers with Apple first, gets a **device token**, and sends that token to your
server.

```bash
curl -s http://localhost:8095/notifications/send -H "Content-Type: application/json" -d '{
  "deviceToken": "740f4707bebcf74f9b7c25d48e3358945f6aa01da5ddb387462c7eaf61bb78a0",
  "title": "New message", "body": "You have a new message from Alice.", "badge": 1 }'
```

```json
{ "accepted": true, "apnsId": "9f595474-5fc7-4b45-a4a8-2a9d8ee1c4a0", "rejectionReason": null }
```

There are three possible outcomes, and it helps to keep them apart:

<img src="images/tables/README/there-are-three-possible-outcomes-and-it-helps-to.webp" width="700" alt="Table: There are three possible outcomes, and it helps to keep them apart (Apple took the message, Apple refused it, for example an unknown token, Apple couldn't be reached, or didn't answer within 10 seconds)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: There are three possible outcomes, and it helps to keep them apart -->
| What happened                                     | Answer                                                        |
|---------------------------------------------------|---------------------------------------------------------------|
| Apple took the message                            | `200`, `accepted: true`. It says nothing about delivery       |
| Apple refused it, for example an unknown token    | `200`, `accepted: false` and a reason such as `BadDeviceToken` |
| Apple couldn't be reached, or didn't answer within 10 seconds | `502`                                             |

</details>

To send for real you need a signing key (`.p8` file) from an Apple developer account. Set `APNS_ENABLED=true`
and the other `APNS_*` values ([section 7](#configuration-reference)). The older way was a `.p12` certificate,
which has to be renewed every year; a signing key doesn't expire.

Without a key the application still starts, so that you can use the other two APIs.
[`ApnsClientConfig`](src/main/java/com/learning/notification/config/ApnsClientConfig.java) creates the client
only when `apns.enabled=true`, and
[`NotificationService`](src/main/java/com/learning/notification/service/NotificationService.java) receives it as
an `Optional`. If it is empty, a call to `/notifications/send` gives `503`.

---

<a id="error-handling"></a>
## 6. ⚠️ <a name="h-06-errors"><img src="images/icons/heading/README/06-errors.svg" height="36" align="middle" alt="Errors"></a>

[`GlobalExceptionHandler`](src/main/java/com/learning/common/web/GlobalExceptionHandler.java) turns every
exception from a controller into the same JSON:

```json
{ "timestamp": "2026-12-23T20:39:37Z", "status": 400, "error": "Bad Request", "message": "size must be between 100 and 1000" }
```

<img src="images/tables/README/errors.webp" width="700" alt="Table: Errors (400, 404, 405, 413, 415, 429, 502, 503, 500)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Errors -->
| Status              | When                                                                          |
|---------------------|-------------------------------------------------------------------------------|
| `400`               | a missing or invalid value, malformed JSON, an unreadable picture, text too long for a QR code |
| `404`               | the account has no secret, or the path doesn't exist                          |
| `405`, `413`, `415` | wrong method, upload over 10 MB, wrong content type                           |
| `429`               | too many attempts to verify a code                                            |
| `502`, `503`        | APNs didn't work, or isn't configured                                         |
| `500`               | anything unexpected. The details are in the log, not in the answer            |

</details>

The one exception is `401`: Spring Security sends it before the request reaches a controller, with an empty
body.

The class extends Spring's `ResponseEntityExceptionHandler`. Without that, the handler for "anything else"
would also catch Spring's own exceptions, and a simple typing mistake in the JSON would look like a server
error.

---

<a id="reference"></a>
## 7. 📚 <a name="h-07-reference"><img src="images/icons/heading/README/07-reference.svg" height="36" align="middle" alt="Reference"></a>

<a id="configuration-reference"></a>
### <span style="color:hsl(47,80%,50%)">Configuration</span>

<img src="images/tables/README/configuration.webp" width="860" alt="Table: Configuration (SERVER_PORT, POSTGRES_HOST, POSTGRES_PORT, POSTGRES_DB, POSTGRES_USER, POSTGRES_PASSWORD, TOTP_ADMIN_USER, TOTP_ADMIN_PASSWORD, TOTP_SECRET_ENCRYPTION_KEY, APNS_ENABLED, APNS_SIGNING_KEY_PATH, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Configuration -->
| Environment variable                              | Default                              | Meaning                                      |
|---------------------------------------------------|--------------------------------------|----------------------------------------------|
| `SERVER_PORT`                                     | `8095`                               |                                              |
| `POSTGRES_HOST`, `POSTGRES_PORT`, `POSTGRES_DB`   | `localhost`, `5432`, `postgres`      | match `docker-compose.yml`                   |
| `POSTGRES_USER`, `POSTGRES_PASSWORD`              | `admin`, `admin`                     |                                              |
| `TOTP_ADMIN_USER`, `TOTP_ADMIN_PASSWORD`          | `admin`, `local-dev-only-change-me`  | the login for `/totp`                        |
| `TOTP_SECRET_ENCRYPTION_KEY`                      | a fixed key for local use            | AES key in Base64, 32 bytes. Create one with `openssl rand -base64 32` |
| `APNS_ENABLED`                                    | `false`                              | whether to create the APNs client            |
| `APNS_SIGNING_KEY_PATH`, `APNS_KEY_ID`, `APNS_TEAM_ID` | empty                           | the `.p8` file, its ID and your team's ID    |
| `APNS_TOPIC`                                      | empty                                | the bundle ID of the app                     |
| `APNS_PRODUCTION`                                 | `false`                              | `false` uses Apple's development server      |

</details>

<a id="data-model"></a>
### <span style="color:hsl(217,80%,58%)">The table `totp_seed`</span>

It is the only table; QR codes and notifications store nothing. Flyway creates it from the three files in
[`db/migration`](src/main/resources/db/migration).

<img src="images/tables/README/the-table-totp-seed.webp" width="700" alt="Table: The table totp_seed (id, account_name, secret, created_at, last_used_step)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: The table totp_seed -->
| Column           | Type           | Meaning                                                           |
|------------------|----------------|-------------------------------------------------------------------|
| `id`             | `BIGSERIAL`    | primary key                                                       |
| `account_name`   | `VARCHAR(100)` | unique, so an account has one secret                              |
| `secret`         | `VARCHAR(255)` | the encrypted secret: Base64 of the 12-byte IV and the ciphertext |
| `created_at`     | `TIMESTAMPTZ`  | when the current secret was created                               |
| `last_used_step` | `BIGINT`       | step of the last accepted code; empty again after a new secret    |

</details>

### <span style="color:hsl(144,80%,58%)">Where to find what</span>

Each of the three packages has the same layout: `web` for the controller, `service` for the logic,
`exception` for its errors. `totp` also has `crypto`, `repository` and `domain`.

The request and response classes aren't in `src/main/java`. The build generates them from the OpenAPI files in
[`src/main/resources/openapi`](src/main/resources/openapi), including the validation rules, such as "exactly
6 digits". To change a field, change the file there.

### <span style="color:hsl(359,80%,58%)">Versions (as of 2026)</span>

Java 27, Spring Boot 4.1.2, Postgres 19, ZXing 3.5.4, `dev.samstevens.totp` 1.7.1 and Pushy 0.15.6. The parent,
`super-pom` 1.2.2, sets the versions of all libraries except Pushy.

---

<a id="what-a-production-system-needs-on-top"></a>
## 8. 🛡️ <a name="h-08-what-a-production-system-needs-on-top"><img src="images/icons/heading/README/08-what-a-production-system-needs-on-top.svg" height="36" align="middle" alt="What a production system needs on top"></a>

- **A user of its own for each account.** There is one login for `/totp`, and whoever has it can act for every
  account. The name of the logged-in user would have to match the `accountName`.
- **Login for the other two APIs.** `/qr` and `/notifications` are open. Once a real Apple key is configured,
  anyone who reaches the server could send notifications to your users.
- **Its own encryption key.** The default key is in this repository, so it protects nothing.
- **A shared store for the attempts.** They are kept in memory: a restart forgets them, and two instances of the
  application would count separately. Redis is a common choice.
- **A maintained TOTP library.** `dev.samstevens.totp` works, but its last release was in November 2020.

The sibling [`learning-totp`](https://github.com/himnay/learning-totp) uses the same library with its Spring Boot
starter and adds recovery codes, for the day the phone is lost.
