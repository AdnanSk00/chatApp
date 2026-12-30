# Spring Boot backend

This Java 21 / Spring Boot 3.5.7 project (`SpringBackend/`) is the primary
backend for ChatApp, paired with the React 19 / Vite frontend (`Frontend/`) and
PostgreSQL. It maps the existing `users` and `messages` tables, validates their
schema at startup, and implements Spring Security + JWT cookie authentication,
REST APIs, WebSocket/STOMP real-time notifications, and Cloudinary image uploads
for profile pictures and chat messages.

The original Node.js backend in `Backend/` is retained only as a legacy
reference, not as a drop-in fallback for the current frontend (`socket.io-client`
has been removed from `Frontend/package.json` in favor of `@stomp/stompjs`).

## Configuration

Set `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`, `DB_SSL`,
`JWT_SECRET`, `CLIENT_URL`, and `APP_TIME_ZONE` in the process environment
before running Maven (for local development with the `local` profile, see
[Local startup](#local-startup)). `JWT_SECRET` must be at least 32 UTF-8 bytes;
changing it invalidates tokens issued by the legacy Node backend. The
application does not read `Backend/.env` automatically; do not copy credentials
into this project or commit them.

Image uploads require `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, and
`CLOUDINARY_API_SECRET`. For local development, set these only in the ignored
`SpringBackend/.env.local` file. Leave them unset to keep the backend startable;
image upload requests then return a configuration error (`503`). Never commit
actual Cloudinary credentials.

`APP_TIME_ZONE` is a required IANA timezone used to interpret the existing
`TIMESTAMP WITHOUT TIME ZONE` message columns before serializing them as UTC
ISO-8601 strings with millisecond precision and a `Z` suffix. Verify this value
against the original Node.js deployment's process timezone before enabling
the Java API in production; do not rely on the JVM's system timezone.

The JDBC driver uses `ssl=true` when `DB_SSL=true`. PostgreSQL JDBC treats
this as certificate and hostname verification (equivalent to `verify-full`).
Set `DB_SSL_ROOT_CERT` to the path of the current AWS RDS CA bundle if it is
not at `${user.home}/.postgresql/root.crt`. The connection fails closed when
the server certificate cannot be verified; do not disable verification to
work around a trust error.

The HikariCP maximum pool size defaults to 10, matching the PostgreSQL
driver's default pool limit in the legacy backend. It can be adjusted with
`DB_POOL_MAX`.

`CLIENT_URL` must be the exact React origin. Credentialed CORS and WebSocket
origin checks are restricted to that one origin. For local development this is
commonly `http://localhost:5173`.

## Local startup

1. Ensure the local PostgreSQL database (`127.0.0.1:5432/chatapp_local`, user
   `chatapp_local_user`) already exists with the `users` and `messages` tables.
   `spring.jpa.hibernate.ddl-auto=validate` creates no tables and no schema
   migration tool is configured, so the tables must pre-exist (for example,
   created by the legacy Node backend's startup).
2. Copy `SpringBackend/.env.local.example` to `SpringBackend/.env.local` and
   fill in local values (`DB_PASSWORD`, `JWT_SECRET`, `CLIENT_URL`,
   `APP_TIME_ZONE`, and optional Cloudinary credentials).
3. Run the backend from the `SpringBackend` directory with the `local` profile:

   ```bash
   mvn spring-boot:run "-Dspring-boot.run.profiles=local"
   ```

   `SpringBackend/.env.local` is imported only when the `local` profile is
   active (`spring.config.import=optional:file:./.env.local[.properties]`).
   `application-local.properties` fixes the local datasource to
   `jdbc:postgresql://127.0.0.1:5432/chatapp_local`, user `chatapp_local_user`,
   `ssl=false`, and `app.auth-cookie.secure=false` for local HTTP development.
4. Configure the React frontend with `VITE_API_BASE_URL` (for example, copy
   `Frontend/.env.example` to `Frontend/.env.development.local` with
   `VITE_API_BASE_URL=http://localhost:8080/api`). `Frontend/vite.config.js`
   does not define a dev proxy, so `VITE_API_BASE_URL` is required for local
   development.

## Authentication and profile

- `POST /api/auth/signup`
- `POST /api/auth/login`
- `POST /api/auth/logout`
- `GET /api/auth/check` (requires the `jwt` cookie)
- `PUT /api/auth/update-profile` (requires the `jwt` cookie; accepts
  `{"profilePic":"data:image/...;base64,..."}`, uploads to Cloudinary, and
  returns the updated user profile)
- `GET /api/auth/test`

JWT cookies retain the `jwt` name, seven-day lifetime, HttpOnly,
SameSite=Strict, and root path. The Secure attribute is enabled by default and
explicitly disabled by the `local` Spring profile for local HTTP development.
JWTs use HS256 and the `userId` claim. The 32-byte minimum for the signing
secret intentionally requires a new key, so existing Node JWTs are no longer
valid. CSRF token handling is not added because the frontend does not send a
CSRF token; the cookie is SameSite=Strict and credentialed CORS allows only
`CLIENT_URL`.

The legacy Node backend's welcome email (Resend) and Arcjet
shield/bot/rate-limit integration are not implemented in `SpringBackend`.

Login returns the same `Invalid credentials` message for an unknown email and
an incorrect password to prevent account enumeration. Signup retains the
existing duplicate-email response. Invalid or expired JWTs return `401` in
Spring rather than the legacy middleware's `500`; React's auth check treats
both as unauthenticated.

## Contacts and chat partners

These endpoints require the authenticated `jwt` cookie and return arrays of
contact objects without password fields:

- `GET /api/messages/contacts` returns every other user alphabetically by
  full name.
- `GET /api/messages/chats` returns users with whom the current user has
  messages, newest conversation first. A partner is included once even when
  messages exist in both directions.

Both responses include `isArchived`, computed from the authenticated user's
existing `archived_chats` JSONB value.

## Archive and unarchive

These endpoints require the authenticated `jwt` cookie and operate only on
the authenticated user's `archived_chats` JSONB value:

- `POST /api/users/{id}/archive` archives an existing chat partner and returns
  `{"archivedChats":[...]}`. Archiving yourself returns `400`; an invalid id
  returns `400`; a missing partner returns `404`.
- `POST /api/users/{id}/unarchive` removes the id from the authenticated
  user's list and returns `{"archivedChats":[...]}`. It is idempotent and can
  remove stale ids.
- `GET /api/users/archived/me` returns
  `{"archivedChats":[...]}` for the authenticated user.

Archive mutations also publish the same `{"archivedChats":[...]}` payload to
the authenticated user's `/user/queue/archivedUpdated` STOMP subscription,
after the database transaction commits.

## Messaging and image uploads

These endpoints require the authenticated `jwt` cookie:

- `GET /api/messages/{id}` returns the latest 100 messages between the
  authenticated user and the requested user in ascending chronological order
  (queried newest-first with an `id` tiebreaker, then reversed).
- `POST /api/messages/send/{id}` accepts text, an image, or both
  (`{"text":"Hello","image":"data:image/...;base64,..."}`) and uses the
  authenticated user as `senderId`. Empty messages, self-messaging, and
  unknown receivers are rejected.

Both `PUT /api/auth/update-profile` and `POST /api/messages/send/{id}` upload
images through Cloudinary and validate both the declared base64 data URI
(`image/png`, `image/jpeg`, `image/webp`, or `image/gif`) and the decoded file
byte signature, while restricting Cloudinary uploads to those four formats. The
backend enforces a 7 MB decoded limit for chat images (~9.3 MB base64, aligned
with the legacy 10 MB JSON payload limit) and a 2 MB decoded limit for profile
pictures; invalid formats, spoofed signatures, or oversized payloads return
`400` (note that Spring still parses the JSON request body before service
validation). Before that parsing, request bodies larger than 64 KB (65,536 bytes)
for `POST /api/auth/login` and `POST /api/auth/signup`, 3 MB (3,145,728 bytes)
for `PUT /api/auth/update-profile`, or 11 MB (11,534,336 bytes) for
`POST /api/messages/send/{id}` are rejected with `413`. The frontend enforces matching file types and size limits in
`MessageInput` (7 MB) and `ProfileHeader` (2 MB).

Message responses contain `id`, `senderId`, `receiverId`, `text`, `image`,
`createdAt`, and `updatedAt`, without nested user data. Hibernate omits unset
timestamp columns on insert so the existing database defaults are used; the
saved row is then refreshed before returning its database-generated timestamps.
This does not change the schema.

After a message is committed, the same `MessageResponse` is sent to the
recipient's `/user/queue/newMessage` destination.

## WebSocket / STOMP

The authenticated WebSocket endpoint is `/ws`; it accepts the HttpOnly `jwt`
cookie through the same JWT filter used by REST. The endpoint allows only the
configured `CLIENT_URL` origin. The handshake principal is derived from the
authenticated database user, and clients cannot publish STOMP messages or
subscribe to another user's destinations.

Subscriptions and payloads:

- Subscribe to `/app/presence` for the current snapshot, a JSON array of user
  IDs serialized as strings.
- Subscribe to `/topic/presence` for presence snapshots after connections and
  disconnections. A user remains online until their last WebSocket session
  disconnects.
- Subscribe to `/user/queue/newMessage` for the message response shape.
- Subscribe to `/user/queue/archivedUpdated` for
  `{"archivedChats":[...]}` updates on the user's own devices.

Message creation remains on the authenticated REST endpoint; sender identity
continues to come from the JWT principal. STOMP is used only for server-pushed
notifications, and the React frontend consumes these subscriptions via
`@stomp/stompjs`.

The STOMP simple broker and `UserPresenceService` session map are in-memory and
single-instance; horizontal scaling across multiple backend instances is not
implemented.

## Build and tests

Run `mvn clean verify` (or `mvn test`) from `SpringBackend` to build and test.
Tests use mocked repositories/services and do not connect to the configured
database. Hibernate remains set to `ddl-auto=validate`; no schema migration
tool is configured.
