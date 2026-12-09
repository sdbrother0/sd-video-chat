#!/usr/bin/env bash
# Деплой на сервер: собирает native-образ локально (на сервере может не хватить памяти
# для native-image), переносит его по ssh и запускает compose.yaml (приложение + coturn).
#
#   ./deploy/deploy.sh
#
# Параметры берутся из deploy/deploy.env (не коммитится, образец — deploy/deploy.env.example)
# или из переменных окружения:
#   DEPLOY_HOST    ssh-адрес сервера             (обязателен, например user@example.org)
#   DEPLOY_DIR     каталог на сервере            (sd-video-chat)
#   PUBLIC_HOST    домен сайта и TURN            (обязателен, например example.org)
#   PUBLIC_IP      публичный IP сервера          (обязателен)
#   CONTEXT_PATH   префикс приложения на сайте   (/chat)
#   TURN_HOST      имя для TURN поверх TLS:443   (turn.$PUBLIC_HOST); режим TURN/TLS
#                  включается сам, если на сервере выполнен deploy/install-turns-nginx.sh
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -f deploy/deploy.env ]; then set -a; . deploy/deploy.env; set +a; fi

HOST="${DEPLOY_HOST:?задайте DEPLOY_HOST в deploy/deploy.env}"
REMOTE_DIR="${DEPLOY_DIR:-sd-video-chat}"
PUBLIC_HOST="${PUBLIC_HOST:?задайте PUBLIC_HOST в deploy/deploy.env}"
PUBLIC_IP="${PUBLIC_IP:?задайте PUBLIC_IP в deploy/deploy.env}"
CONTEXT_PATH="${CONTEXT_PATH:-/chat}"
TURN_HOST="${TURN_HOST:-turn.$PUBLIC_HOST}"
APP_BIND="127.0.0.1:8081"

# Одно SSH-соединение на весь деплой: сервер может блокировать частые подключения
CTL="$(mktemp -u /tmp/sd-deploy-ssh.XXXXXX)"
SSH_OPTS=(-o ControlMaster=auto -o ControlPath="$CTL" -o ControlPersist=60)
trap 'command ssh "${SSH_OPTS[@]}" -O exit "$HOST" 2>/dev/null || true' EXIT
ssh() { command ssh "${SSH_OPTS[@]}" "$@"; }
scp() { command scp "${SSH_OPTS[@]}" "$@"; }

echo ">> Сборка образа"
docker build -t sd-video-chat:native .

echo ">> Перенос образа на $HOST"
docker save sd-video-chat:native | gzip | ssh "$HOST" 'gunzip | docker load'

echo ">> Файлы"
ssh "$HOST" "mkdir -p $REMOTE_DIR/deploy/site"
scp compose.yaml "$HOST:$REMOTE_DIR/"
scp deploy/turnserver.conf deploy/nginx-sd-video-chat.conf deploy/install-nginx.sh \
  deploy/nginx-stream-turns.conf deploy/install-turns-nginx.sh "$HOST:$REMOTE_DIR/deploy/"
# Параметры сервера — для install-nginx.sh и install-turns-nginx.sh
printf 'PUBLIC_HOST=%s\nPUBLIC_IP=%s\nTURN_HOST=%s\n' "$PUBLIC_HOST" "$PUBLIC_IP" "$TURN_HOST" \
  | ssh "$HOST" "cat > $REMOTE_DIR/deploy/deploy.env"
# Необязательные локальные файлы сайта (не коммитятся)
[ -f deploy/nginx-local.conf ] && scp deploy/nginx-local.conf "$HOST:$REMOTE_DIR/deploy/"
[ -f deploy/site/index.html ] && scp deploy/site/index.html "$HOST:$REMOTE_DIR/deploy/site/"

echo ">> Запуск"
ssh "$HOST" bash -s -- "$REMOTE_DIR" "$PUBLIC_HOST" "$PUBLIC_IP" "$CONTEXT_PATH" "$APP_BIND" "$TURN_HOST" <<'REMOTE'
set -euo pipefail
cd "$1"
umask 077
touch .env
# Несекретные параметры сервера выставляем при каждом деплое
set_var() { grep -v "^$1=" .env > .env.tmp || true; echo "$1=$2" >> .env.tmp; mv .env.tmp .env; }
set_var PUBLIC_HOST "$2"
set_var PUBLIC_IP "$3"
set_var CONTEXT_PATH "$4"
set_var APP_BIND "$5"
# Режим TURN/TLS — только если nginx уже принимает TURN поверх TLS на 443
if [ -f /etc/nginx/sd-video-chat-stream.conf ]; then
  set_var TURN_TLS_URL "turns:$6:443?transport=tcp"
else
  set_var TURN_TLS_URL ""
fi
# Секрет TURN создаётся один раз и с сервера не уходит
grep -q '^TURN_SECRET=.' .env || echo "TURN_SECRET=$(head -c 32 /dev/urandom | base64 | tr -d '/+=')" >> .env
# Файлы от прежней раскладки (до единого compose.yaml)
rm -f turnserver.conf turnserver.conf.generated nginx-sd-video-chat.conf install-nginx.sh index.html
export TURN_CONFIG_HASH="$(sha256sum deploy/turnserver.conf | cut -c1-16)"
docker compose up -d --no-build --remove-orphans
docker image prune -f >/dev/null
REMOTE

echo ">> Проверка"
ssh "$HOST" "for i in \$(seq 1 20); do curl -fsS -o /dev/null http://$APP_BIND$CONTEXT_PATH/ && echo 'OK: приложение отвечает на $APP_BIND$CONTEXT_PATH/' && exit 0; sleep 0.5; done; echo 'Приложение не отвечает'; docker logs --tail 50 sd-video-chat; exit 1"
ssh "$HOST" 'docker ps --filter name=sd-video-chat --format "   {{.Names}}: {{.Status}}"'
