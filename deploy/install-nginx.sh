#!/usr/bin/env bash
# Подключает /chat к nginx (и локальные дополнения из nginx-local.conf, если он есть). Запускать на сервере через sudo.
set -euo pipefail
SITE=/etc/nginx/sites-available/default
SNIPPET=/etc/nginx/snippets/sd-video-chat.conf
HERE="$(cd "$(dirname "$0")" && pwd)"
# PUBLIC_HOST — домен сайта; deploy.sh кладёт его в deploy.env рядом со скриптом
if [ -f "$HERE/deploy.env" ]; then set -a; . "$HERE/deploy.env"; set +a; fi
SITE_HOST="${SITE_HOST:-${PUBLIC_HOST:?задайте PUBLIC_HOST}}"
SITE_HOST_RE="${SITE_HOST//./\\.}"
BACKUP="$SITE.bak-$(date +%Y%m%d-%H%M%S)"

cp "$HERE/nginx-sd-video-chat.conf" "$SNIPPET"
# Свои location для сайта — в nginx-local.conf рядом со скриптом (не коммитится)
if [ -f "$HERE/nginx-local.conf" ]; then printf '\n' >> "$SNIPPET"; cat "$HERE/nginx-local.conf" >> "$SNIPPET"; fi
cp -a "$SITE" "$BACKUP"
if ! grep -q "include snippets/sd-video-chat.conf;" "$SITE"; then
  # Вставляем в первый (https) server-блок сразу после его server_name
  sed -i "0,/^\\s*server_name .*\\b$SITE_HOST_RE\\b.*;/s//&\\n\\tinclude snippets\\/sd-video-chat.conf;/" "$SITE"
fi
if nginx -t; then
  systemctl reload nginx
  echo "nginx перезагружен. Бэкап конфига: $BACKUP"
else
  echo "Ошибка в конфиге, откатываю изменения"
  cp -a "$BACKUP" "$SITE"
  exit 1
fi
