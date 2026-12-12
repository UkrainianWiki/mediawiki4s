#!/usr/bin/env bash
# Installs the throw-away wiki. Run by scripts/mediawiki-container.sh up; does nothing the second time.
set -euo pipefail
cd /var/www/html
ENV_FILE=/var/www/data/mediawiki4s.env
[ -f "$ENV_FILE" ] && exit 0
secret() { php -r 'echo bin2hex(random_bytes(16));'; }   # 32 characters, the length a bot password needs
ADMIN_PASSWORD="$(secret)"
BOT_PASSWORD="$(secret)"
VANDAL_PASSWORD="$(secret)"
PATROLLER_PASSWORD="$(secret)"
# Passwords go on command lines, visible to local users for a moment: accepted for a disposable
# loopback wiki (createBotPassword has no file option).
php maintenance/run.php install --dbtype=sqlite --dbpath=/var/www/data \
  --server="${MEDIAWIKI4S_SERVER:?}" --scriptpath="" --lang=en --pass="$ADMIN_PASSWORD" \
  ExampleWiki ExampleAdmin
cat >> LocalSettings.php <<'PHP'
$wgEnableUploads = true;
$wgPasswordAttemptThrottle = [];
// The suppression rights of an oversighter, as a group of its own (stock MediaWiki has none).
$wgGroupPermissions['suppress']['hideuser'] = true;
$wgGroupPermissions['suppress']['suppressrevision'] = true;
$wgGroupPermissions['suppress']['suppressionlog'] = true;
$wgGroupPermissions['suppress']['viewsuppressed'] = true;
$wgGroupPermissions['suppress']['deletedhistory'] = true;
$wgGroupPermissions['suppress']['deletedtext'] = true;
$wgGroupPermissions['suppress']['deleterevision'] = true;
$wgGroupPermissions['suppress']['deletelogentry'] = true;
PHP
php maintenance/run.php createAndPromote --force --custom-groups suppress ExampleAdmin > /dev/null
# createBotPassword echoes the password on success; keep it out of the output of up.
php maintenance/run.php createBotPassword --appid ExampleBot \
  --grants basic,highvolume,editpage,createeditmovepage,uploadfile,uploadeditmovefile,blockusers,viewdeleted,delete,protect,oversight \
  ExampleAdmin "$BOT_PASSWORD" > /dev/null
# An account without rights (the vandal) and a sysop (the patroller), each with a bot password.
php maintenance/run.php createAndPromote --force ExampleVandal "$VANDAL_PASSWORD" > /dev/null
php maintenance/run.php createAndPromote --force --sysop ExamplePatroller "$PATROLLER_PASSWORD" > /dev/null
for account in Vandal Patroller; do
  password_var="${account^^}_PASSWORD"
  php maintenance/run.php createBotPassword --appid ExampleBot \
    --grants basic,editpage,createeditmovepage,delete \
    "Example$account" "${!password_var}" > /dev/null
done
chown -R www-data:www-data /var/www/data images cache
umask 077
cat > "$ENV_FILE" <<EOF
export MEDIAWIKI4S_CONTAINER=1
export MEDIAWIKI4S_CONTAINER_URL=${MEDIAWIKI4S_SERVER}/api.php
export MEDIAWIKI4S_CONTAINER_BOT_USER=ExampleAdmin@ExampleBot
export MEDIAWIKI4S_CONTAINER_BOT_PASSWORD=${BOT_PASSWORD}
export MEDIAWIKI4S_CONTAINER_ADMIN_USER=ExampleAdmin
export MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD=${ADMIN_PASSWORD}
export MEDIAWIKI4S_CONTAINER_VANDAL_USER=ExampleVandal@ExampleBot
export MEDIAWIKI4S_CONTAINER_VANDAL_PASSWORD=${VANDAL_PASSWORD}
export MEDIAWIKI4S_CONTAINER_PATROLLER_USER=ExamplePatroller@ExampleBot
export MEDIAWIKI4S_CONTAINER_PATROLLER_PASSWORD=${PATROLLER_PASSWORD}
EOF
