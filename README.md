# sd-video-chat

[English](README.en.md) | **Русский**

Групповой видеочат и текстовый чат в браузере. Без регистрации и установки: создаёшь комнату, отправляешь ссылку собеседникам.

![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F?logo=springboot&logoColor=white)
![Java 25](https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white)
![GraalVM native](https://img.shields.io/badge/GraalVM-native%20image-F29111?logo=oracle&logoColor=white)
![WebRTC](https://img.shields.io/badge/WebRTC-mesh-333333?logo=webrtc&logoColor=white)

![Звонок на троих](docs/screenshot.png)

## Возможности

- **Комнаты по ссылке.** Кнопка «Начать новый чат» создаёт комнату. Её ссылку можно отправить кому угодно.
- **Постоянные комнаты с именами.** Комната «Семья» живёт по адресу `/room/semya`, не удаляется сама и хранит переписку на диске (том `chat-data`). Удалить её может только тот, кто создал (ключ владельца хранится в его браузере).
- **Групповые звонки.** По умолчанию до 8 участников, видео и звук идут напрямую между браузерами (WebRTC).
- **Текстовый чат** в той же комнате, скрыт по умолчанию и открывается кнопкой 💬. Новые участники видят историю сообщений.
- **Без камеры.** Можно войти с выключенными камерой и микрофоном и общаться только текстом.
- **Управление во время звонка.** Камеру и микрофон можно включать и выключать в любой момент. При выключении камера освобождается полностью, индикатор гаснет.
- **Работа через NAT.** Встроенный TURN-сервер (coturn) пересылает видео, если участники не могут соединиться напрямую.
- **Режим TURN/TLS :443** (значок 🛡️). Видео идёт только через наш TURN поверх TLS на порту 443, как обычный HTTPS. Подходит для сетей, где доступен только TCP 443. Режим выбирается при создании комнаты, а потом создатель переключает его в лобби или кнопкой 🛡️ в списке комнат. В звонке включённый режим показывает метка «🛡️ TURN/TLS»; участники звонка переходят на новый режим сразу, без переподключения.
- **Native-бинарник.** Образ GraalVM стартует примерно за 0,03 с и занимает около 50 МБ памяти.
- **Русский и английский.** Язык определяется по браузеру, переключатель RU/EN в углу; выбор запоминается. Переводы — в `static/js/i18n.js`, сервер отдаёт ошибки кодами.
- **Фронтенд без сборки.** Обычные HTML, CSS и JS.

## Установка на сервер

Коротко: как поднять чат по адресу `https://example.org/chat/`. Подробности — в разделах ниже.

**Что нужно**
- Сервер на Ubuntu или Debian с публичным IPv4, Docker с Compose v2, nginx, certbot. Около 6 ГБ памяти для сборки native-образа (если на сервере меньше, соберите локально, см. [Деплой на свой сервер](#деплой-на-свой-сервер)).
- Домен. Имена DNS:

| Имя | Запись | Зачем | Обязательно |
|---|---|---|---|
| `example.org` | A → IP сервера | сайт и чат по HTTPS, адрес TURN-сервера | да |
| `turn.example.org` | A → тот же IP | режим TURN/TLS :443 для сетей, где открыт только HTTPS | нет |

**Шаги**

1. Создайте A-запись `example.org` → IP сервера (и `turn.example.org`, если нужен режим TURN/TLS).
2. Откройте на файрволе порты `80/tcp`, `443/tcp`, `3478/udp`, `3478/tcp`, `49160-49359/udp`.
3. Получите сертификат: в `/etc/nginx/sites-available/default` укажите `server_name example.org;`, затем
   ```bash
   sudo certbot --nginx -d example.org
   ```
4. Склонируйте проект и заполните `.env`:
   ```bash
   git clone https://github.com/sdbrother0/sd-video-chat.git && cd sd-video-chat
   cp .env.example .env
   ```
   ```ini
   PUBLIC_HOST=example.org
   PUBLIC_IP=203.0.113.10        # публичный IP сервера
   TURN_SECRET=...               # openssl rand -hex 32
   CONTEXT_PATH=/chat
   APP_BIND=127.0.0.1:8081
   ```
5. Запустите приложение и coturn:
   ```bash
   docker compose up -d --build
   ```
6. Подключите чат к nginx:
   ```bash
   sudo PUBLIC_HOST=example.org ./deploy/install-nginx.sh
   ```
7. Откройте `https://example.org/chat/`.

Необязательно — режим TURN/TLS :443 (нужна запись `turn.example.org`):
```bash
sudo PUBLIC_HOST=example.org PUBLIC_IP=203.0.113.10 ./deploy/install-turns-nginx.sh
# затем в .env: TURN_TLS_URL=turns:turn.example.org:443?transport=tcp
docker compose up -d
```

## Быстрый старт (Docker Compose)

Нужны Docker с Compose v2 и около 6 ГБ свободной памяти для сборки native-образа.

```bash
git clone <url> sd-video-chat && cd sd-video-chat
cp .env.example .env
# заполните в .env: PUBLIC_HOST, PUBLIC_IP и TURN_SECRET (openssl rand -hex 32)
docker compose up -d --build
```

Будут запущены два сервиса:

| Сервис | Контейнер | Что делает | Порты |
|---|---|---|---|
| `app` | `sd-video-chat` | Страницы, REST, WebSocket-сигналинг, текстовый чат | `APP_BIND` (по умолчанию `127.0.0.1:8081`) |
| `coturn` | `sd-video-chat-turn` | TURN-ретранслятор для видео | `3478/udp`, `3478/tcp`, `49160-49359/udp` (сеть хоста) |

Откройте http://localhost:8081.

> **Камера работает только по HTTPS.** Браузеры дают доступ к камере и микрофону только на `https://` или на `localhost`. Чтобы звать людей с других компьютеров, поставьте приложение за reverse proxy с сертификатом (см. [Деплой за nginx](#деплой-за-nginx)).

Управление:

```bash
docker compose logs -f          # логи обоих сервисов
docker compose ps               # статус
docker compose down             # остановить
docker compose up -d --build    # пересобрать и перезапустить после изменений
```

## Конфигурация

### `.env` (для Docker Compose)

| Переменная | Обязательна | Описание |
|---|---|---|
| `PUBLIC_HOST` | да | Домен или IP, по которому браузеры обращаются к TURN |
| `PUBLIC_IP` | да | Публичный IPv4 сервера. На нём слушает coturn и выделяет порты для ретрансляции. Для локального запуска укажите IP компьютера в локальной сети |
| `TURN_SECRET` | да | Общий секрет приложения и coturn: `openssl rand -hex 32` |
| `APP_BIND` | нет | Адрес и порт приложения, по умолчанию `127.0.0.1:8081`. Для прямого доступа без прокси: `0.0.0.0:8081` |
| `CONTEXT_PATH` | нет | Префикс, если приложение живёт не в корне сайта, например `/chat` |
| `MAX_PARTICIPANTS` | нет | Максимум участников в комнате, по умолчанию 8 |
| `TURN_TLS_URL` | нет | TURN поверх TLS для режима TURN/TLS, например `turns:turn.example.org:443?transport=tcp`. Пусто — опции нет |

`.env` содержит секрет и не коммитится (он в `.gitignore`). Образец лежит в `.env.example`.

### Свойства приложения

Файл `src/main/resources/application.properties`. Любое свойство можно переопределить переменной окружения: `chat.max-participants` → `CHAT_MAX_PARTICIPANTS`.

| Свойство | По умолчанию | Описание |
|---|---|---|
| `server.port` | `8081` | Порт (или переменная `PORT`) |
| `server.servlet.context-path` | — | Префикс приложения, например `/chat` |
| `chat.max-participants` | `8` | Максимум людей в комнате |
| `chat.history-size` | `200` | Сколько последних сообщений хранить |
| `chat.empty-room-ttl` | `24h` | Через сколько удалять пустую временную комнату |
| `chat.data-dir` | `data` (`/data` в Docker) | Каталог для `rooms.json` с постоянными комнатами |
| `chat.max-permanent-rooms` | `50` | Сколько постоянных комнат можно создать |
| `chat.ice-servers[n].urls[m]` | STUN Google | STUN-серверы |
| `chat.turn.urls[n]` | — | Адреса TURN, например `turn:example.org:3478?transport=udp` |
| `chat.turn.secret` | — | Секрет TURN (`static-auth-secret` в coturn). Без него TURN выключен |
| `chat.turn.credential-ttl` | `12h` | Сколько действуют выданные участнику логин и пароль TURN |

Настройки coturn лежат в [`deploy/turnserver.conf`](deploy/turnserver.conf): диапазон портов, квоты, запрет внутренних сетей.

## Разработка

Нужен JDK 25. Gradle скачивается wrapper'ом.

```bash
./gradlew bootRun     # http://localhost:8081, без TURN (только STUN)
./gradlew test        # unit- и интеграционные тесты
./gradlew bootJar     # build/libs/sd-video-chat-0.0.1-SNAPSHOT.jar
```

Фронтенд лежит в `src/main/resources/static`. После правок достаточно обновить страницу (при запуске через `bootRun`).

### Native image без Docker

Нужна [GraalVM 25](https://github.com/graalvm/graalvm-ce-builds/releases), это требование Spring Boot 4.2.

```bash
export GRAALVM_HOME=/path/to/graalvm-25
./gradlew nativeCompile               # build/native/nativeCompile/sd-video-chat
./gradlew nativeTest                  # тесты внутри native-образа
```

Набор бинов фиксируется при сборке (AOT), а `application*.properties` и переменные окружения читаются при запуске как обычно.

### HTTPS без прокси

Для быстрой проверки в локальной сети можно использовать самоподписанный сертификат:

```bash
keytool -genkeypair -alias videochat -keyalg RSA -keysize 2048 -storetype PKCS12 \
  -keystore keystore.p12 -validity 3650 -storepass changeit -dname "CN=localhost"
./gradlew bootRun --args='--spring.profiles.active=https'   # https://<ip>:8443
```

## Деплой за nginx

Рекомендуемая схема: приложение слушает только `127.0.0.1`, а nginx отдаёт его по HTTPS под префиксом.

```
браузер ──https──► nginx :443 ──/chat/───► app 127.0.0.1:8081   (страницы, REST)
                               └/chat/ws/─► app (WebSocket)
браузер ──udp/tcp─► coturn :3478, :49160-49359                   (видео, если нет прямого пути)
браузер ◄────────── WebRTC напрямую ──────────► браузер           (видео в обычном случае)
```

1. В `.env` задайте `CONTEXT_PATH=/chat` и `APP_BIND=127.0.0.1:8081`.
2. Подключите [`deploy/nginx-sd-video-chat.conf`](deploy/nginx-sd-video-chat.conf) внутри `server { listen 443 ssl; ... }`:
   ```nginx
   include snippets/sd-video-chat.conf;
   ```
   Сниппет проксирует `/chat/`, отдельно `/chat/ws/` с заголовками `Upgrade` и передаёт `X-Forwarded-*`. Без них Spring отклонит WebSocket по проверке Origin.
3. Откройте на файрволе порты `3478/udp`, `3478/tcp` и `49160-49359/udp`.

Скрипт [`deploy/install-nginx.sh`](deploy/install-nginx.sh) делает шаг 2 автоматически. Он копирует сниппет, вставляет `include` в первый `server_name` сайта, проверяет `nginx -t`, при ошибке откатывает изменения и перезагружает nginx. Домен сайта скрипт берёт из `PUBLIC_HOST`.

### Деплой на свой сервер

Приложение работает по адресу `https://<домен>/chat/`. Параметры сервера задаются в `deploy/deploy.env` (файл не коммитится):

```bash
cp deploy/deploy.env.example deploy/deploy.env   # и заполнить DEPLOY_HOST, PUBLIC_HOST, PUBLIC_IP
./deploy/deploy.sh                                                        # обновить приложение и coturn
ssh -t user@example.org 'sudo ~/sd-video-chat/deploy/install-nginx.sh'    # только при изменении nginx-конфига
```

`deploy.sh` делает следующее:
- собирает native-образ локально, потому что серверу не хватает памяти для `native-image`;
- переносит образ через `docker save | ssh docker load`;
- копирует `compose.yaml` и `deploy/` в `~/sd-video-chat`, туда же кладёт `deploy/deploy.env` с параметрами сервера для скриптов nginx;
- выставляет в серверном `.env` параметры сервера (`PUBLIC_HOST`, `PUBLIC_IP`, `CONTEXT_PATH`, `APP_BIND`);
- генерирует `TURN_SECRET` при первом запуске (секрет остаётся только на сервере);
- выполняет `docker compose up -d`.

Скрипт работает через одно SSH-соединение, так как сервер блокирует частые подключения.

Свои дополнения для сайта можно держать локально, они не коммитятся, а `deploy.sh` копирует их на сервер, если они есть:
- `deploy/nginx-local.conf` — дополнительные `location` (например, редиректы), `install-nginx.sh` дописывает их в сниппет;
- `deploy/site/index.html` — главная страница сайта.

### Режим TURN/TLS :443

Для сетей, где UDP и нестандартные порты недоступны, а HTTPS работает. В комнате с включённым режимом 🛡 браузеры шлют медиа только через TURN поверх TLS на 443 порту, на отдельном имени `turn.<домен>`:

```
браузер ──TLS:443, SNI=turn.example.org───► nginx stream ──TLS снят──► coturn TCP 3478 ──► собеседник
браузер ──TLS:443, SNI=example.org────────► nginx stream ──как есть──► nginx http 127.0.0.1:8443 (сайт)
```

1. Добавьте A-запись `turn.<домен>` → IP сервера.
2. На сервере: `sudo ~/sd-video-chat/deploy/install-turns-nginx.sh`. Скрипт ставит `libnginx-mod-stream`, получает сертификат Let's Encrypt, переводит сайт на `127.0.0.1:8443` (адрес клиента передаётся через PROXY protocol), проверяет сайт и TURN, при ошибке всё откатывает.
3. Локально: `./deploy/deploy.sh`. Он видит `/etc/nginx/sd-video-chat-stream.conf` и выставляет `TURN_TLS_URL`.

Режим выбирается при создании комнаты; у постоянной комнаты создатель может переключать его кнопкой 🛡 в списке. Действует на тех, кто входит после изменения.

## Как это устроено

- **Медиа** идёт напрямую между браузерами по WebRTC в mesh-топологии: каждый участник соединён с каждым. Медиасервер не нужен, но нагрузка на клиента растёт с числом участников, поэтому есть лимит. Для больших комнат нужен SFU (LiveKit, mediasoup, Janus).
- **Сервер** хранит комнаты в памяти и через WebSocket передаёт сигналинг WebRTC (SDP, ICE-кандидаты), сообщения чата и состояние камер и микрофонов. Видео через него не идёт.
- **Согласование** сделано по схеме [perfect negotiation](https://developer.mozilla.org/en-US/docs/Web/API/WebRTC_API/Perfect_negotiation). Поэтому камеру можно включить посреди звонка без переподключения, а одновременные офферы не ломают соединение.
- **TURN.** При входе в комнату каждый участник получает временные учётные данные по схеме TURN REST API:
  - `username = <срок>:<id>`;
  - `credential = base64(HMAC-SHA1(secret, username))`.

  coturn проверяет их тем же секретом, поэтому посторонние не могут пользоваться сервером как открытым ретранслятором. Ретрансляция во внутренние сети (`127.0.0.0/8`, `10/8`, `172.16/12`, `192.168/16` и т.д.) запрещена.

### HTTP API

| Метод | Путь | Описание |
|---|---|---|
| `POST` | `/api/rooms` | Без тела или `{"bypass": true}` — временная комната → `201 {"id", "permanent": false, "bypass", "participants", "maxParticipants", "ownerKey"}` |
| `POST` | `/api/rooms` | `{"name": "Семья", "permanent": true, "bypass": false}` — постоянная комната → `201 {..., "name", "ownerKey"}`; `409`, если имя занято или достигнут лимит |
| `GET` | `/api/rooms` | Список постоянных комнат |
| `GET` | `/api/rooms/{id}` | Информация о комнате или `404` |
| `PATCH` | `/api/rooms/{id}` | `{"bypass": true}` — включить/выключить режим TURN/TLS в любой комнате, заголовок `X-Owner-Key` (ключ создателя есть в ответе `POST` и для временной комнаты). Участникам приходит по WebSocket `{"type": "room", "bypass", "relayOnly", "iceServers"}` |
| `GET` | `/api/config` | `{"bypassAvailable"}` — настроен ли режим TURN/TLS |
| `DELETE` | `/api/rooms/{id}` | Удалить постоянную комнату, заголовок `X-Owner-Key` → `204`, `403` или `404`. Участников выгоняет с кодом закрытия `4410` |
| `GET` | `/room/{id}` | Страница комнаты |
| `WS` | `/ws/rooms/{id}` | Сигналинг и чат |

### WebSocket-протокол

JSON-сообщения с полем `type`.

| Направление | `type` | Поля |
|---|---|---|
| клиент → сервер | `join` | `name`, `audio`, `video` |
| клиент → сервер | `signal` | `to`, `data` (SDP или ICE-кандидат, сервер их не разбирает) |
| клиент → сервер | `chat` | `text` (до 2000 символов) |
| клиент → сервер | `state` | `audio`, `video` |
| клиент → сервер | `ping` | — (keep-alive каждые 25 с) |
| сервер → клиент | `welcome` | `selfId`, `peers[]`, `history[]`, `iceServers[]` |
| сервер → клиент | `peer-joined` / `peer-left` | `peer` / `id` |
| сервер → клиент | `signal` | `from`, `data` |
| сервер → клиент | `chat` | `message {from, name, text, ts}` |
| сервер → клиент | `peer-state` | `id`, `audio`, `video` |
| сервер → клиент | `error` | `code` (`ROOM_NOT_FOUND`, `ROOM_FULL`, …), `message` |

## Структура проекта

```
├── compose.yaml                  # app + coturn
├── .env.example                  # образец настроек для compose
├── Dockerfile                    # сборка native-бинарника в GraalVM и минимальный runtime-образ
├── deploy/
│   ├── turnserver.conf           # конфиг coturn
│   ├── nginx-sd-video-chat.conf  # сниппет nginx: /chat/, WebSocket
│   ├── install-nginx.sh          # подключение сниппета к nginx (sudo)
│   ├── install-turns-nginx.sh    # режим TURN/TLS :443 (sudo)
│   ├── nginx-stream-turns.conf   # nginx stream для TURN/TLS
│   ├── deploy.env.example        # образец параметров деплоя
│   └── deploy.sh                 # деплой на сервер по ssh
└── src/main/
    ├── java/com/sdvideochat/
    │   ├── config/               # ChatProperties (chat.*), IceServers (STUN + временные учётки TURN)
    │   ├── room/                 # Room, RoomRegistry (в памяти), Participant, ChatMessage
    │   ├── web/                  # REST /api/rooms, страница /room/{id}
    │   └── ws/                   # SignalingHandler, протокол, настройки WebSocket
    └── resources/static/         # index.html, room.html, css/, js/
```

## Проверка и диагностика

- **Проверить TURN:** откройте комнату с `?relay=1`, например `https://example.org/chat/room/<id>?relay=1`. Браузер будет слать медиа только через TURN, и если видео есть, TURN исправен.
- **Нет видео у собеседника, «Подключение…» висит.** Проверьте, что порты coturn открыты снаружи, а `PUBLIC_IP` указан верно (`docker compose logs coturn`).
- **WebSocket не подключается за прокси.** Проверьте, что nginx передаёт `Upgrade`, `Connection` и `X-Forwarded-Proto`.
- **Камера недоступна.** Страница открыта не по `https://` (и не на `localhost`), либо доступ запрещён в настройках браузера.

## Ограничения

- Временные комнаты хранятся в памяти и пропадают при перезапуске, постоянные — в файле `rooms.json`. Рассчитано на один экземпляр приложения.
- Авторизации нет: во временную комнату попадает любой, у кого есть ссылка (12 случайных символов). Список постоянных комнат виден всем на главной странице.
- Mesh-топология рассчитана примерно на 6–8 участников.
- TURN поверх TLS доступен только в комнатах с режимом TURN/TLS. В обычных комнатах в самых закрытых сетях, где разрешён только HTTPS, соединение может не установиться.
