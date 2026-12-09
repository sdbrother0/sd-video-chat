#!/usr/bin/env bash
# Включает режим TURN/TLS: TURN поверх TLS на 443 порту (см. nginx-stream-turns.conf).
# Запускать на сервере через sudo, когда A-запись TURN_HOST уже указывает на сервер:
#
#   sudo ~/sd-video-chat/deploy/install-turns-nginx.sh
#
# Что делает:
#   1. ставит модуль nginx stream (libnginx-mod-stream);
#   2. получает сертификат Let's Encrypt для TURN_HOST (certbot, продлевается сам);
#   3. переводит сайт с 443 на 127.0.0.1:8443, а 443 отдаёт nginx stream;
#   4. проверяет, что сайт и TURN отвечают; при любой ошибке возвращает всё как было.
# После этого запустите deploy/deploy.sh: он увидит настройку и включит режим в приложении.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
# Параметры сервера: deploy.sh кладёт их в deploy.env рядом со скриптом
if [ -f "$HERE/deploy.env" ]; then set -a; . "$HERE/deploy.env"; set +a; fi
SITE_HOST="${SITE_HOST:-${PUBLIC_HOST:?задайте PUBLIC_HOST}}"
TURN_HOST="${TURN_HOST:-turn.$SITE_HOST}"
PUBLIC_IP="${PUBLIC_IP:?задайте PUBLIC_IP}"
SITE=/etc/nginx/sites-available/default
MAIN=/etc/nginx/nginx.conf
STREAM=/etc/nginx/sd-video-chat-stream.conf
TS="$(date +%Y%m%d-%H%M%S)"

[ "$(id -u)" -eq 0 ] || { echo "Запустите через sudo"; exit 1; }

if [ -f "$STREAM" ]; then
  echo "Уже установлено ($STREAM). Обновляю только конфиг stream."
fi

echo ">> DNS"
resolved="$(getent ahostsv4 "$TURN_HOST" | awk 'NR==1 {print $1}')"
if [ "$resolved" != "$PUBLIC_IP" ]; then
  echo "$TURN_HOST указывает на '${resolved:-ничего}', а нужно $PUBLIC_IP."
  echo "Добавьте A-запись $TURN_HOST → $PUBLIC_IP и повторите, когда она появится."
  exit 1
fi

echo ">> Модуль nginx stream"
if ! dpkg -s libnginx-mod-stream >/dev/null 2>&1; then
  apt-get update -qq
  apt-get install -y libnginx-mod-stream
fi

echo ">> Сертификат для $TURN_HOST"
if [ ! -e "/etc/letsencrypt/live/$TURN_HOST/fullchain.pem" ]; then
  # Проверку Let's Encrypt проходит через порт 80, его мы не трогаем. После продления
  # перезагружаем nginx, чтобы stream подхватил новый сертификат.
  certbot certonly --nginx -d "$TURN_HOST" --non-interactive --agree-tos \
    --deploy-hook "systemctl reload nginx"
fi

echo ">> Конфигурация nginx"
cp -a "$SITE" "$SITE.bak-$TS"
cp -a "$MAIN" "$MAIN.bak-$TS"
[ -f "$STREAM" ] && cp -a "$STREAM" "$STREAM.bak-$TS"

rollback() {
  echo "!! Ошибка, возвращаю прежнюю конфигурацию nginx"
  cp -a "$SITE.bak-$TS" "$SITE"
  cp -a "$MAIN.bak-$TS" "$MAIN"
  if [ -f "$STREAM.bak-$TS" ]; then cp -a "$STREAM.bak-$TS" "$STREAM"; else rm -f "$STREAM"; fi
  nginx -t && systemctl restart nginx
  exit 1
}

sed -e "s/__TURN_HOST__/$TURN_HOST/g" -e "s/__PUBLIC_IP__/$PUBLIC_IP/g" \
  "$HERE/nginx-stream-turns.conf" > "$STREAM"

grep -q "include $STREAM;" "$MAIN" || printf '\n# sd-video-chat: TURN поверх TLS на 443\ninclude %s;\n' "$STREAM" >> "$MAIN"

if grep -qE '^\s*listen 443 ssl; # managed by Certbot' "$SITE"; then
  sed -i \
    -e 's|^\(\s*\)listen 443 ssl; # managed by Certbot|\1# sd-video-chat: порт 443 слушает nginx stream (sd-video-chat-stream.conf)\n\1listen 127.0.0.1:8443 ssl proxy_protocol;\n\1set_real_ip_from 127.0.0.1;\n\1real_ip_header proxy_protocol;|' \
    -e 's|^\(\s*\)listen \[::\]:443 ssl ipv6only=on; # managed by Certbot|\1# &|' \
    "$SITE"
elif ! grep -q 'listen 127.0.0.1:8443 ssl proxy_protocol;' "$SITE"; then
  echo "Не нашёл в $SITE строку 'listen 443 ssl; # managed by Certbot'"
  rollback
fi

nginx -t || rollback
# restart, а не reload: порт 443 переходит от http к stream
systemctl restart nginx || rollback

echo ">> Проверка"
sleep 1
code="$(curl -sS -o /dev/null -w '%{http_code}' --resolve "$SITE_HOST:443:$PUBLIC_IP" "https://$SITE_HOST/chat/" || true)"
[ "$code" = "200" ] || { echo "Сайт ответил '$code' вместо 200"; rollback; }
subject="$(openssl s_client -connect "$PUBLIC_IP:443" -servername "$TURN_HOST" </dev/null 2>/dev/null \
  | openssl x509 -noout -subject 2>/dev/null || true)"
case "$subject" in
  *"$TURN_HOST"*) ;;
  *) echo "На $TURN_HOST:443 не тот сертификат: '$subject'"; rollback ;;
esac

echo "Готово: сайт работает, $TURN_HOST:443 принимает TURN поверх TLS."
echo "Бэкапы: $SITE.bak-$TS, $MAIN.bak-$TS"
echo "Теперь запустите deploy/deploy.sh, чтобы включить режим в приложении."
