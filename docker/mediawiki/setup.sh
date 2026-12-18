#!/usr/bin/env bash
# Installs the throw-away wiki. Run by scripts/mediawiki-container.sh up; does nothing the second time.
# From the environment up passes: MEDIAWIKI4S_SERVER, the wiki's address; MEDIAWIKI4S_SITENAME, its
# name (ExampleWiki); MEDIAWIKI4S_VARIABLE_SUFFIX, appended to every variable name of the environment
# file (empty for the first wiki, _2 and _3 for the others).
# With MEDIAWIKI4S_SETUP_TRACE=1 the script changes no directory, reads and writes no file and runs
# no PHP: every action goes through run, append_to or write_file, which print it on a descriptor of
# its own (the script's own redirections would swallow stdout), and every password prints as
# {secret}. MEDIAWIKI4S_SETUP_VERSION then stands for the image's MEDIAWIKI_MAJOR_VERSION.
set -euo pipefail
TRACE="${MEDIAWIKI4S_SETUP_TRACE:-}"
VERSION="${MEDIAWIKI4S_SETUP_VERSION:-${MEDIAWIKI_MAJOR_VERSION:-}}"
if [ -n "$TRACE" ]; then exec 3>&1; fi
# run {command…}: runs a command, or prints it. Its redirections are not part of the trace.
run() {
  if [ -z "$TRACE" ]; then "$@"; return; fi
  echo "run $*" >&3
  # A command whose output the script reads gets the answer it would give.
  case "$*" in
    "php maintenance/run.php sql --json"*) echo '{"n": "2"}' ;;
  esac
}
# append_to {file}: appends the text on stdin to the file.
append_to() {
  if [ -z "$TRACE" ]; then cat >> "$1"; return; fi
  echo "append $1" >&3
  cat >&3
  echo end >&3
}
# write_file {file}: replaces the file with the text on stdin.
write_file() {
  if [ -z "$TRACE" ]; then cat > "$1"; return; fi
  echo "write $1" >&3
  cat >&3
  echo end >&3
}
SITENAME="${MEDIAWIKI4S_SITENAME:-ExampleWiki}"
S="${MEDIAWIKI4S_VARIABLE_SUFFIX:-}"
ENV_FILE=/var/www/data/mediawiki4s.env
if [ -z "$TRACE" ]; then
  cd /var/www/html
  [ -f "$ENV_FILE" ] && exit 0
fi
secret() {   # 32 characters, the length a bot password needs
  if [ -n "$TRACE" ]; then echo '{secret}'; else php -r 'echo bin2hex(random_bytes(16));'; fi
}
ADMIN_PASSWORD="$(secret)"
BOT_PASSWORD="$(secret)"
VANDAL_PASSWORD="$(secret)"
PATROLLER_PASSWORD="$(secret)"
ORACLE_PASSWORD="$(secret)"
ORACLE_BLOCKED_PASSWORD="$(secret)"
ORACLE_HIDDEN_PASSWORD="$(secret)"
# Passwords go on command lines, visible to local users for a moment: accepted for a disposable
# loopback wiki (createBotPassword has no file option).
run php maintenance/run.php install --dbtype=sqlite --dbpath=/var/www/data \
  --server="${MEDIAWIKI4S_SERVER:?}" --scriptpath="" --lang=en --pass="$ADMIN_PASSWORD" \
  "$SITENAME" ExampleAdmin
append_to LocalSettings.php <<'PHP'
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
run php maintenance/run.php createAndPromote --force --custom-groups suppress ExampleAdmin > /dev/null
# createBotPassword echoes the password on success; keep it out of the output of up.
run php maintenance/run.php createBotPassword --appid ExampleBot \
  --grants basic,highvolume,editpage,createeditmovepage,uploadfile,uploadeditmovefile,blockusers,viewdeleted,delete,protect,oversight \
  ExampleAdmin "$BOT_PASSWORD" > /dev/null
# An account without rights (the vandal) and a sysop (the patroller), each with a bot password; the
# patroller's also has `patrol`, so the response oracle's sysop reader may ask for patrol flags.
run php maintenance/run.php createAndPromote --force ExampleVandal "$VANDAL_PASSWORD" > /dev/null
run php maintenance/run.php createAndPromote --force --sysop ExamplePatroller "$PATROLLER_PASSWORD" > /dev/null
for account in Vandal Patroller; do
  password_var="${account^^}_PASSWORD"
  grants=basic,editpage,createeditmovepage,delete
  if [ "$account" = Patroller ]; then grants="$grants,patrol"; fi
  run php maintenance/run.php createBotPassword --appid ExampleBot \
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
  run php maintenance/run.php createAndPromote --force --custom-groups oracle "Example$account" \
    "${!password_var}" > /dev/null
  run php maintenance/run.php createBotPassword --appid ExampleBot \
    --grants basic,highvolume,editpage,createeditmovepage \
    "Example$account" "${!password_var}" > /dev/null
done
# Two language prefixes (stock interwiki.list has none), so [[de:…]] and [[fr:…]] are language links
# ($wgInterwikiMagic): not local, not transcludable. sql's --status reads SQLite's affected rows as 0,
# so the rows are counted afterwards instead.
run php maintenance/run.php sql --query "INSERT INTO interwiki
  (iw_prefix, iw_url, iw_api, iw_wikiid, iw_local, iw_trans) VALUES
  ('de', 'https://de.example.org/wiki/\$1', '', '', 0, 0),
  ('fr', 'https://fr.example.org/wiki/\$1', '', '', 0, 0)" > /dev/null
run php maintenance/run.php sql --json --query "SELECT COUNT(*) AS n FROM interwiki
  WHERE iw_prefix IN ('de', 'fr') AND iw_local = 0 AND iw_trans = 0" | grep -q '"n": "2"' ||
  { echo "setup: the interwiki rows de and fr are missing" >&2; exit 1; }
run chown -R www-data:www-data /var/www/data images cache
run umask 077
write_file "$ENV_FILE" <<EOF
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
