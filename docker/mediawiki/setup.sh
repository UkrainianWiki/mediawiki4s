#!/usr/bin/env bash
# Installs the throw-away wiki. Run by scripts/mediawiki-container.sh up; does nothing the second time.
set -euo pipefail
cd /var/www/html
ENV_FILE=/var/www/data/mediawiki4s.env
[ -f "$ENV_FILE" ] && exit 0
secret() { php -r 'echo bin2hex(random_bytes(16));'; }   # 32 characters, the length a bot password needs
ADMIN_PASSWORD="$(secret)"
BOT_PASSWORD="$(secret)"
# Passwords go on command lines, visible to local users for a moment: accepted for a disposable
# loopback wiki (createBotPassword has no file option).
php maintenance/run.php install --dbtype=sqlite --dbpath=/var/www/data \
  --server="${MEDIAWIKI4S_SERVER:?}" --scriptpath="" --lang=en --pass="$ADMIN_PASSWORD" \
  ExampleWiki ExampleAdmin
cat >> LocalSettings.php <<'PHP'
$wgEnableUploads = true;
$wgPasswordAttemptThrottle = [];
PHP
# createBotPassword echoes the password on success; keep it out of the output of up.
php maintenance/run.php createBotPassword --appid ExampleBot \
  --grants basic,highvolume,editpage,createeditmovepage,uploadfile,uploadeditmovefile,delete,protect \
  ExampleAdmin "$BOT_PASSWORD" > /dev/null
chown -R www-data:www-data /var/www/data images cache
umask 077
cat > "$ENV_FILE" <<EOF
export MEDIAWIKI4S_CONTAINER=1
export MEDIAWIKI4S_CONTAINER_URL=${MEDIAWIKI4S_SERVER}/api.php
export MEDIAWIKI4S_CONTAINER_BOT_USER=ExampleAdmin@ExampleBot
export MEDIAWIKI4S_CONTAINER_BOT_PASSWORD=${BOT_PASSWORD}
export MEDIAWIKI4S_CONTAINER_ADMIN_USER=ExampleAdmin
export MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD=${ADMIN_PASSWORD}
EOF
