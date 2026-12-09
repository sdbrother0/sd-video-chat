# sd-video-chat

**English** | [Русский](README.md)

Group video calls and text chat in the browser. No sign-up, nothing to install: create a room and send the link to the people you want to talk to.

![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F?logo=springboot&logoColor=white)
![Java 25](https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white)
![GraalVM native](https://img.shields.io/badge/GraalVM-native%20image-F29111?logo=oracle&logoColor=white)
![WebRTC](https://img.shields.io/badge/WebRTC-mesh-333333?logo=webrtc&logoColor=white)

![A three-way call](docs/screenshot.png)

## Features

- **Rooms by link.** The "Start a new chat" button creates a room. Its link can be sent to anyone.
- **Permanent named rooms.** A room named "Family" lives at `/room/family`, is never removed automatically and keeps its message history on disk (the `chat-data` volume). Only its creator can delete it (the owner key is stored in their browser).
- **Group calls.** Up to 8 participants by default; video and audio go directly between browsers (WebRTC).
- **Text chat** in the same room, hidden by default and opened with the 💬 button. New participants see the message history.
- **No camera required.** You can join with the camera and microphone off and use text only.
- **In-call controls.** Turn the camera and microphone on and off at any time. When the camera is turned off it is fully released and its indicator light goes out.
- **Works behind NAT.** A bundled TURN server (coturn) relays video when participants cannot connect directly.
- **TURN/TLS :443 mode** (🛡️ icon). Video goes only through our TURN server over TLS on port 443, like ordinary HTTPS. Meant for networks where only TCP 443 is reachable. The mode is chosen when the room is created; afterwards the creator can switch it in the lobby or with the 🛡️ button in the room list. During a call the "🛡️ TURN/TLS" label shows the mode is on; participants switch to the new mode immediately, without reconnecting.
- **Native binary.** The GraalVM image starts in about 0.03 s and uses about 50 MB of memory.
- **Russian and English.** The language is detected from the browser, with an RU/EN switch in the corner; the choice is remembered. Translations live in `static/js/i18n.js`; the server returns errors as codes.
- **No frontend build.** Plain HTML, CSS and JS.

## Installing on a server

In short: how to run the chat at `https://example.org/chat/`. Details are in the sections below.

**Requirements**
- An Ubuntu or Debian server with a public IPv4 address, Docker with Compose v2, nginx and certbot. About 6 GB of memory to build the native image (if the server has less, build locally, see [Deploying to your own server](#deploying-to-your-own-server)).
- A domain. DNS names:

| Name | Record | Purpose | Required |
|---|---|---|---|
| `example.org` | A → server IP | the site and chat over HTTPS, the TURN server address | yes |
| `turn.example.org` | A → the same IP | TURN/TLS :443 mode for networks where only HTTPS is open | no |

**Steps**

1. Create an A record `example.org` → server IP (and `turn.example.org` if you want TURN/TLS mode).
2. Open ports `80/tcp`, `443/tcp`, `3478/udp`, `3478/tcp` and `49160-49359/udp` in the firewall.
3. Get a certificate: set `server_name example.org;` in `/etc/nginx/sites-available/default`, then
   ```bash
   sudo certbot --nginx -d example.org
   ```
4. Clone the project and fill in `.env`:
   ```bash
   git clone https://github.com/sdbrother0/sd-video-chat.git && cd sd-video-chat
   cp .env.example .env
   ```
   ```ini
   PUBLIC_HOST=example.org
   PUBLIC_IP=203.0.113.10        # the server's public IP
   TURN_SECRET=...               # openssl rand -hex 32
   CONTEXT_PATH=/chat
   APP_BIND=127.0.0.1:8081
   ```
5. Start the app and coturn:
   ```bash
   docker compose up -d --build
   ```
6. Hook the chat into nginx:
   ```bash
   sudo PUBLIC_HOST=example.org ./deploy/install-nginx.sh
   ```
7. Open `https://example.org/chat/`.

Optional: TURN/TLS :443 mode (needs the `turn.example.org` record):
```bash
sudo PUBLIC_HOST=example.org PUBLIC_IP=203.0.113.10 ./deploy/install-turns-nginx.sh
# then in .env: TURN_TLS_URL=turns:turn.example.org:443?transport=tcp
docker compose up -d
```

## Quick start (Docker Compose)

You need Docker with Compose v2 and about 6 GB of free memory to build the native image.

```bash
git clone <url> sd-video-chat && cd sd-video-chat
cp .env.example .env
# fill in .env: PUBLIC_HOST, PUBLIC_IP and TURN_SECRET (openssl rand -hex 32)
docker compose up -d --build
```

Two services are started:

| Service | Container | What it does | Ports |
|---|---|---|---|
| `app` | `sd-video-chat` | Pages, REST, WebSocket signaling, text chat | `APP_BIND` (default `127.0.0.1:8081`) |
| `coturn` | `sd-video-chat-turn` | TURN relay for video | `3478/udp`, `3478/tcp`, `49160-49359/udp` (host network) |

Open http://localhost:8081.

> **The camera only works over HTTPS.** Browsers allow camera and microphone access only on `https://` or on `localhost`. To invite people from other computers, put the app behind a reverse proxy with a certificate (see [Deploying behind nginx](#deploying-behind-nginx)).

Management:

```bash
docker compose logs -f          # logs of both services
docker compose ps               # status
docker compose down             # stop
docker compose up -d --build    # rebuild and restart after changes
```

## Configuration

### `.env` (for Docker Compose)

| Variable | Required | Description |
|---|---|---|
| `PUBLIC_HOST` | yes | Domain or IP browsers use to reach TURN |
| `PUBLIC_IP` | yes | The server's public IPv4. coturn listens on it and allocates relay ports there. For a local run, use the computer's LAN IP |
| `TURN_SECRET` | yes | Secret shared by the app and coturn: `openssl rand -hex 32` |
| `APP_BIND` | no | App address and port, default `127.0.0.1:8081`. For direct access without a proxy: `0.0.0.0:8081` |
| `CONTEXT_PATH` | no | Prefix if the app does not live at the site root, e.g. `/chat` |
| `MAX_PARTICIPANTS` | no | Maximum participants per room, default 8 |
| `TURN_TLS_URL` | no | TURN over TLS for TURN/TLS mode, e.g. `turns:turn.example.org:443?transport=tcp`. Empty — the option is not offered |

`.env` contains a secret and is not committed (it is in `.gitignore`). A template is in `.env.example`.

### Application properties

File `src/main/resources/application.properties`. Any property can be overridden with an environment variable: `chat.max-participants` → `CHAT_MAX_PARTICIPANTS`.

| Property | Default | Description |
|---|---|---|
| `server.port` | `8081` | Port (or the `PORT` variable) |
| `server.servlet.context-path` | — | App prefix, e.g. `/chat` |
| `chat.max-participants` | `8` | Maximum people per room |
| `chat.history-size` | `200` | How many recent messages to keep |
| `chat.empty-room-ttl` | `24h` | When to remove an empty temporary room |
| `chat.data-dir` | `data` (`/data` in Docker) | Directory for `rooms.json` with permanent rooms |
| `chat.max-permanent-rooms` | `50` | How many permanent rooms can be created |
| `chat.ice-servers[n].urls[m]` | Google STUN | STUN servers |
| `chat.turn.urls[n]` | — | TURN addresses, e.g. `turn:example.org:3478?transport=udp` |
| `chat.turn.secret` | — | TURN secret (`static-auth-secret` in coturn). Without it TURN is off |
| `chat.turn.credential-ttl` | `12h` | How long the TURN username and password given to a participant stay valid |

coturn settings are in [`deploy/turnserver.conf`](deploy/turnserver.conf): port range, quotas, blocked internal networks.

## Development

You need JDK 25. Gradle is downloaded by the wrapper.

```bash
./gradlew bootRun     # http://localhost:8081, no TURN (STUN only)
./gradlew test        # unit and integration tests
./gradlew bootJar     # build/libs/sd-video-chat-0.0.1-SNAPSHOT.jar
```

The frontend is in `src/main/resources/static`. After editing, just reload the page (when running with `bootRun`).

### Native image without Docker

Requires [GraalVM 25](https://github.com/graalvm/graalvm-ce-builds/releases), as Spring Boot 4.2 does.

```bash
export GRAALVM_HOME=/path/to/graalvm-25
./gradlew nativeCompile               # build/native/nativeCompile/sd-video-chat
./gradlew nativeTest                  # tests inside the native image
```

The set of beans is fixed at build time (AOT), while `application*.properties` and environment variables are read at startup as usual.

### HTTPS without a proxy

For a quick test on a local network you can use a self-signed certificate:

```bash
keytool -genkeypair -alias videochat -keyalg RSA -keysize 2048 -storetype PKCS12 \
  -keystore keystore.p12 -validity 3650 -storepass changeit -dname "CN=localhost"
./gradlew bootRun --args='--spring.profiles.active=https'   # https://<ip>:8443
```

## Deploying behind nginx

Recommended setup: the app listens only on `127.0.0.1`, and nginx serves it over HTTPS under a prefix.

```
browser ──https──► nginx :443 ──/chat/───► app 127.0.0.1:8081   (pages, REST)
                               └/chat/ws/─► app (WebSocket)
browser ──udp/tcp─► coturn :3478, :49160-49359                   (video when there is no direct path)
browser ◄────────── WebRTC directly ──────────► browser          (video in the usual case)
```

1. In `.env` set `CONTEXT_PATH=/chat` and `APP_BIND=127.0.0.1:8081`.
2. Include [`deploy/nginx-sd-video-chat.conf`](deploy/nginx-sd-video-chat.conf) inside `server { listen 443 ssl; ... }`:
   ```nginx
   include snippets/sd-video-chat.conf;
   ```
   The snippet proxies `/chat/`, and separately `/chat/ws/` with the `Upgrade` headers, and passes `X-Forwarded-*`. Without them Spring rejects the WebSocket on the Origin check.
3. Open ports `3478/udp`, `3478/tcp` and `49160-49359/udp` in the firewall.

The [`deploy/install-nginx.sh`](deploy/install-nginx.sh) script does step 2 automatically. It copies the snippet, inserts the `include` after the site's first `server_name`, runs `nginx -t`, rolls back on error and reloads nginx. It takes the site's domain from `PUBLIC_HOST`.

### Deploying to your own server

The app runs at `https://<domain>/chat/`. Server parameters are set in `deploy/deploy.env` (not committed):

```bash
cp deploy/deploy.env.example deploy/deploy.env   # and fill in DEPLOY_HOST, PUBLIC_HOST, PUBLIC_IP
./deploy/deploy.sh                                                        # update the app and coturn
ssh -t user@example.org 'sudo ~/sd-video-chat/deploy/install-nginx.sh'    # only when the nginx config changes
```

`deploy.sh` does the following:
- builds the native image locally, because the server lacks the memory for `native-image`;
- transfers the image with `docker save | ssh docker load`;
- copies `compose.yaml` and `deploy/` to `~/sd-video-chat`, and puts `deploy/deploy.env` with the server parameters there for the nginx scripts;
- sets the server parameters in the server's `.env` (`PUBLIC_HOST`, `PUBLIC_IP`, `CONTEXT_PATH`, `APP_BIND`);
- generates `TURN_SECRET` on the first run (the secret stays on the server only);
- runs `docker compose up -d`.

The script uses a single SSH connection, because the server blocks frequent connections.

You can keep your own site additions locally; they are not committed, and `deploy.sh` copies them to the server if present:
- `deploy/nginx-local.conf` — extra `location` blocks (e.g. redirects); `install-nginx.sh` appends them to the snippet;
- `deploy/site/index.html` — the site's home page.

### TURN/TLS :443 mode

For networks where UDP and non-standard ports are blocked but HTTPS works. In a room with the 🛡 mode on, browsers send media only through TURN over TLS on port 443, on a separate name `turn.<domain>`:

```
browser ──TLS:443, SNI=turn.example.org───► nginx stream ──TLS removed──► coturn TCP 3478 ──► peer
browser ──TLS:443, SNI=example.org────────► nginx stream ──as is───────► nginx http 127.0.0.1:8443 (site)
```

1. Add an A record `turn.<domain>` → server IP.
2. On the server: `sudo ~/sd-video-chat/deploy/install-turns-nginx.sh`. The script installs `libnginx-mod-stream`, gets a Let's Encrypt certificate, moves the site to `127.0.0.1:8443` (the client address is passed via the PROXY protocol), checks the site and TURN, and rolls everything back on error.
3. Locally: `./deploy/deploy.sh`. It sees `/etc/nginx/sd-video-chat-stream.conf` and sets `TURN_TLS_URL`.

The mode is chosen when a room is created; for a permanent room the creator can toggle it with the 🛡 button in the list. It applies to those who join after the change.

## How it works

- **Media** goes directly between browsers over WebRTC in a mesh topology: every participant is connected to every other. No media server is needed, but client load grows with the number of participants, hence the limit. Larger rooms need an SFU (LiveKit, mediasoup, Janus).
- **The server** keeps rooms in memory and relays WebRTC signaling (SDP, ICE candidates), chat messages and camera/microphone state over WebSocket. Video does not pass through it.
- **Negotiation** follows the [perfect negotiation](https://developer.mozilla.org/en-US/docs/Web/API/WebRTC_API/Perfect_negotiation) pattern. That is why the camera can be turned on mid-call without reconnecting, and simultaneous offers do not break the connection.
- **TURN.** On joining a room each participant gets temporary credentials following the TURN REST API scheme:
  - `username = <expiry>:<id>`;
  - `credential = base64(HMAC-SHA1(secret, username))`.

  coturn checks them with the same secret, so outsiders cannot use the server as an open relay. Relaying to internal networks (`127.0.0.0/8`, `10/8`, `172.16/12`, `192.168/16`, etc.) is forbidden.

### HTTP API

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/rooms` | No body or `{"bypass": true}` — temporary room → `201 {"id", "permanent": false, "bypass", "participants", "maxParticipants", "ownerKey"}` |
| `POST` | `/api/rooms` | `{"name": "Family", "permanent": true, "bypass": false}` — permanent room → `201 {..., "name", "ownerKey"}`; `409` if the name is taken or the limit is reached |
| `GET` | `/api/rooms` | List of permanent rooms |
| `GET` | `/api/rooms/{id}` | Room info or `404` |
| `PATCH` | `/api/rooms/{id}` | `{"bypass": true}` — turn TURN/TLS mode on/off in any room, header `X-Owner-Key` (the creator's key is in the `POST` response, for temporary rooms too). Participants receive `{"type": "room", "bypass", "relayOnly", "iceServers"}` over WebSocket |
| `GET` | `/api/config` | `{"bypassAvailable"}` — whether TURN/TLS mode is configured |
| `DELETE` | `/api/rooms/{id}` | Delete a permanent room, header `X-Owner-Key` → `204`, `403` or `404`. Participants are disconnected with close code `4410` |
| `GET` | `/room/{id}` | Room page |
| `WS` | `/ws/rooms/{id}` | Signaling and chat |

### WebSocket protocol

JSON messages with a `type` field.

| Direction | `type` | Fields |
|---|---|---|
| client → server | `join` | `name`, `audio`, `video` |
| client → server | `signal` | `to`, `data` (SDP or ICE candidate; the server does not parse them) |
| client → server | `chat` | `text` (up to 2000 characters) |
| client → server | `state` | `audio`, `video` |
| client → server | `ping` | — (keep-alive every 25 s) |
| server → client | `welcome` | `selfId`, `peers[]`, `history[]`, `iceServers[]` |
| server → client | `peer-joined` / `peer-left` | `peer` / `id` |
| server → client | `signal` | `from`, `data` |
| server → client | `chat` | `message {from, name, text, ts}` |
| server → client | `peer-state` | `id`, `audio`, `video` |
| server → client | `error` | `code` (`ROOM_NOT_FOUND`, `ROOM_FULL`, …), `message` |

## Project structure

```
├── compose.yaml                  # app + coturn
├── .env.example                  # settings template for compose
├── Dockerfile                    # builds the native binary in GraalVM and a minimal runtime image
├── deploy/
│   ├── turnserver.conf           # coturn config
│   ├── nginx-sd-video-chat.conf  # nginx snippet: /chat/, WebSocket
│   ├── install-nginx.sh          # hooks the snippet into nginx (sudo)
│   ├── install-turns-nginx.sh    # TURN/TLS :443 mode (sudo)
│   ├── nginx-stream-turns.conf   # nginx stream for TURN/TLS
│   ├── deploy.env.example        # deploy parameters template
│   └── deploy.sh                 # deploys to the server over ssh
└── src/main/
    ├── java/com/sdvideochat/
    │   ├── config/               # ChatProperties (chat.*), IceServers (STUN + temporary TURN credentials)
    │   ├── room/                 # Room, RoomRegistry (in memory), Participant, ChatMessage
    │   ├── web/                  # REST /api/rooms, page /room/{id}
    │   └── ws/                   # SignalingHandler, protocol, WebSocket config
    └── resources/static/         # index.html, room.html, css/, js/
```

## Testing and troubleshooting

- **Test TURN:** open a room with `?relay=1`, e.g. `https://example.org/chat/room/<id>?relay=1`. The browser will send media only through TURN; if video works, TURN is fine.
- **No video from the other side, "Connecting…" hangs.** Check that the coturn ports are open from outside and that `PUBLIC_IP` is correct (`docker compose logs coturn`).
- **WebSocket does not connect behind a proxy.** Check that nginx passes `Upgrade`, `Connection` and `X-Forwarded-Proto`.
- **Camera unavailable.** The page is not opened over `https://` (and not on `localhost`), or access is denied in the browser settings.

## Limitations

- Temporary rooms are kept in memory and disappear on restart; permanent ones are stored in `rooms.json`. Designed for a single app instance.
- There is no authentication: anyone with the link (12 random characters) can enter a temporary room. The list of permanent rooms is visible to everyone on the home page.
- The mesh topology is designed for about 6–8 participants.
- TURN over TLS is available only in rooms with TURN/TLS mode. In ordinary rooms, on the most locked-down networks where only HTTPS is allowed, the connection may fail.
