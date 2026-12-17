#!/usr/bin/env bash
# Installs the throw-away wiki. Run by scripts/mediawiki-container.sh up; does nothing the second time.
# From the environment up passes: MEDIAWIKI4S_SERVER, the wiki's address; MEDIAWIKI4S_SITENAME, its
# name (ExampleWiki); MEDIAWIKI4S_VARIABLE_SUFFIX, appended to every variable name of the environment
# file (empty for the first wiki, _2 and _3 for the others).
set -euo pipefail
SITENAME="${MEDIAWIKI4S_SITENAME:-ExampleWiki}"
S="${MEDIAWIKI4S_VARIABLE_SUFFIX:-}"
cd /var/www/html
ENV_FILE=/var/www/data/mediawiki4s.env
[ -f "$ENV_FILE" ] && exit 0
secret() { php -r 'echo bin2hex(random_bytes(16));'; }   # 32 characters, the length a bot password needs
ADMIN_PASSWORD="$(secret)"
BOT_PASSWORD="$(secret)"
VANDAL_PASSWORD="$(secret)"
PATROLLER_PASSWORD="$(secret)"
ORACLE_PASSWORD="$(secret)"
ORACLE_BLOCKED_PASSWORD="$(secret)"
ORACLE_HIDDEN_PASSWORD="$(secret)"
# Passwords go on command lines, visible to local users for a moment: accepted for a disposable
# loopback wiki (createBotPassword has no file option).
php maintenance/run.php install --dbtype=sqlite --dbpath=/var/www/data \
  --server="${MEDIAWIKI4S_SERVER:?}" --scriptpath="" --lang=en --pass="$ADMIN_PASSWORD" \
  "$SITENAME" ExampleAdmin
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
// The response oracle's accounts seed without rate limits, as a group of their own; the other
// accounts keep the stock limits.
$wgGroupPermissions['oracle']['noratelimit'] = true;
PHP
php maintenance/run.php createAndPromote --force --custom-groups suppress ExampleAdmin > /dev/null
# createBotPassword echoes the password on success; keep it out of the output of up.
php maintenance/run.php createBotPassword --appid ExampleBot \
  --grants basic,highvolume,editpage,createeditmovepage,uploadfile,uploadeditmovefile,blockusers,viewdeleted,delete,protect,oversight \
  ExampleAdmin "$BOT_PASSWORD" > /dev/null
# An account without rights (the vandal) and a sysop (the patroller), each with a bot password; the
# patroller's also has `patrol`, so the response oracle's sysop reader may ask for patrol flags.
php maintenance/run.php createAndPromote --force ExampleVandal "$VANDAL_PASSWORD" > /dev/null
php maintenance/run.php createAndPromote --force --sysop ExamplePatroller "$PATROLLER_PASSWORD" > /dev/null
for account in Vandal Patroller; do
  password_var="${account^^}_PASSWORD"
  grants=basic,editpage,createeditmovepage,delete
  if [ "$account" = Patroller ]; then grants="$grants,patrol"; fi
  php maintenance/run.php createBotPassword --appid ExampleBot \
    --grants "$grants" \
    "Example$account" "${!password_var}" > /dev/null
done
# The response oracle's own accounts: one that edits, one it blocks and one it blocks with the name
# hidden; no other spec uses them. They are in the group `oracle` (`noratelimit`), which their bot
# passwords carry through `highvolume`.
for account in Oracle OracleBlocked OracleHidden; do
  case "$account" in
    Oracle) password_var=ORACLE_PASSWORD ;;
    OracleBlocked) password_var=ORACLE_BLOCKED_PASSWORD ;;
    OracleHidden) password_var=ORACLE_HIDDEN_PASSWORD ;;
  esac
  php maintenance/run.php createAndPromote --force --custom-groups oracle "Example$account" \
    "${!password_var}" > /dev/null
  php maintenance/run.php createBotPassword --appid ExampleBot \
    --grants basic,highvolume,editpage,createeditmovepage \
    "Example$account" "${!password_var}" > /dev/null
done
# Two language prefixes (stock interwiki.list has none), so [[de:…]] and [[fr:…]] are language links
# ($wgInterwikiMagic): not local, not transcludable. sql's --status reads SQLite's affected rows as 0,
# so the rows are counted afterwards instead.
php maintenance/run.php sql --query "INSERT INTO interwiki
  (iw_prefix, iw_url, iw_api, iw_wikiid, iw_local, iw_trans) VALUES
  ('de', 'https://de.example.org/wiki/\$1', '', '', 0, 0),
  ('fr', 'https://fr.example.org/wiki/\$1', '', '', 0, 0)" > /dev/null
php maintenance/run.php sql --json --query "SELECT COUNT(*) AS n FROM interwiki
  WHERE iw_prefix IN ('de', 'fr') AND iw_local = 0 AND iw_trans = 0" | grep -q '"n": "2"' ||
  { echo "setup: the interwiki rows de and fr are missing" >&2; exit 1; }
chown -R www-data:www-data /var/www/data images cache
umask 077
cat > "$ENV_FILE" <<EOF
export MEDIAWIKI4S_CONTAINER${S}=1
export MEDIAWIKI4S_CONTAINER_URL${S}=${MEDIAWIKI4S_SERVER}/api.php
export MEDIAWIKI4S_CONTAINER_BOT_USER${S}=ExampleAdmin@ExampleBot
export MEDIAWIKI4S_CONTAINER_BOT_PASSWORD${S}=${BOT_PASSWORD}
export MEDIAWIKI4S_CONTAINER_ADMIN_USER${S}=ExampleAdmin
export MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD${S}=${ADMIN_PASSWORD}
export MEDIAWIKI4S_CONTAINER_VANDAL_USER${S}=ExampleVandal@ExampleBot
export MEDIAWIKI4S_CONTAINER_VANDAL_PASSWORD${S}=${VANDAL_PASSWORD}
export MEDIAWIKI4S_CONTAINER_PATROLLER_USER${S}=ExamplePatroller@ExampleBot
export MEDIAWIKI4S_CONTAINER_PATROLLER_PASSWORD${S}=${PATROLLER_PASSWORD}
export MEDIAWIKI4S_CONTAINER_ORACLE_USER${S}=ExampleOracle@ExampleBot
export MEDIAWIKI4S_CONTAINER_ORACLE_PASSWORD${S}=${ORACLE_PASSWORD}
export MEDIAWIKI4S_CONTAINER_ORACLE_BLOCKED_USER${S}=ExampleOracleBlocked@ExampleBot
export MEDIAWIKI4S_CONTAINER_ORACLE_BLOCKED_PASSWORD${S}=${ORACLE_BLOCKED_PASSWORD}
export MEDIAWIKI4S_CONTAINER_ORACLE_HIDDEN_USER${S}=ExampleOracleHidden@ExampleBot
export MEDIAWIKI4S_CONTAINER_ORACLE_HIDDEN_PASSWORD${S}=${ORACLE_HIDDEN_PASSWORD}
EOF
