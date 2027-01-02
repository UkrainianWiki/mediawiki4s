#!/usr/bin/env bash
# Installs the throw-away wiki. Run by scripts/mediawiki-container.sh up; does nothing the second time.
# From the environment up passes: MEDIAWIKI4S_SERVER, the wiki's address; MEDIAWIKI4S_SITENAME, its
# name (ExampleWiki); MEDIAWIKI4S_VARIABLE_SUFFIX, appended to every variable name of the environment
# file (empty for the first wiki, _2 and _3 for the others).
# With MEDIAWIKI4S_SETUP_TRACE=1 the script changes no directory, reads and writes no file and runs
# no PHP: every action goes through run, append_to or write_file, which print it on a descriptor of
# its own (the script's own redirections would swallow stdout), and every password prints as
# {secret}. MEDIAWIKI4S_SETUP_VERSION then stands for the image's MEDIAWIKI_MAJOR_VERSION.
#
# The version (1.27 to 1.48) decides from a static table, never by probing the files, so each
# version's trace is fixed. What a version lacks is recorded as a finding, one line
# `{kind}\t{detail}` of /var/www/data/mediawiki4s.findings, written only when there is one:
#
# - 1.27 to 1.39: no maintenance/run.php (1.40), so php maintenance/{script}.php; no finding.
# - 1.27 to 1.34: no createBotPassword.php (1.35), so eval.php makes the bot passwords;
#   botpassword-made-by-eval\t{account} for each.
# - 1.27 to 1.32: no grant oversight (1.33), left out of the bot password;
#   grant-missing\toversight.
# - 1.27 to 1.30: no --json of sql.php (1.31), so the interwiki rows are not counted;
#   check-skipped\tinterwiki-rows.
# - 1.32 and 1.33: install.php has no --server (1.34) and refuses an option it does not register
#   (1.27 to 1.31 accept one, and the installer reads it), so the server is set by a line of
#   LocalSettings.php instead; no finding.
# - 1.33: the installer picks APCu for the main cache, and its cache takes no lock in a PHP command
#   line without apc.enable_cli, so createAndPromote refuses a new account (usernameinprogress);
#   the maintenance scripts run with apc.enable_cli=1; no finding.
#
# The rest is the same on every version: install.php's other options, createAndPromote's --force,
# --sysop and --custom-groups, the other grants and the suppression rights all exist from 1.27.
set -euo pipefail
TRACE="${MEDIAWIKI4S_SETUP_TRACE:-}"
VERSION="${MEDIAWIKI4S_SETUP_VERSION:-${MEDIAWIKI_MAJOR_VERSION:-}}"
if ! [[ "$VERSION" =~ ^1\.(2[7-9]|3[0-9]|4[0-8])$ ]]; then
  echo "setup: version $VERSION is not in 1.27 to 1.48" >&2
  exit 1
fi
if [ -n "$TRACE" ]; then exec 3>&1; fi
# at_least {1.minor}: whether the version is that one or later.
at_least() {
  [ "${VERSION#1.}" -ge "${1#1.}" ]
}
# run {command…}: runs a command, or prints it. Its redirections are not part of the trace.
run() {
  if [ -z "$TRACE" ]; then "$@"; return; fi
  echo "run $*" >&3
  # A command whose output the script reads gets the answer it would give.
  case "$*" in
    "php maintenance/run.php sql --json"* | "php "*"maintenance/sql.php --json"*) echo '{"n": "2"}' ;;
  esac
}
# export_var {name} {value} and unset_var {name}: set and clear a variable of the environment.
export_var() {
  if [ -z "$TRACE" ]; then export "$1=$2"; return; fi
  echo "export $1=$2" >&3
}
unset_var() {
  if [ -z "$TRACE" ]; then unset "$1"; return; fi
  echo "unset $1" >&3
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
# mw_script {script}: sets MW to the command of a maintenance script, run.php's from 1.40.
mw_script() {
  if at_least 1.40; then MW=(php maintenance/run.php "$1"); return; fi
  if [ "$VERSION" = 1.33 ]; then MW=(php -d apc.enable_cli=1); else MW=(php); fi
  MW+=("maintenance/$1.php")
}
# mw {script} {argument…}: runs a maintenance script.
mw() {
  mw_script "$1"
  shift
  run "${MW[@]}" "$@"
}
# eval_php {name=value…}: runs the PHP on stdin with eval.php, the variables in its environment.
# eval.php reads a line of at most 1023 bytes and evaluates each line on its own, so the code is
# joined into one line (no // comments in it) and exits 1 itself on a failure (eval.php's own
# catch would go on and end with 0).
eval_php() {
  local code
  code="$(sed 's/^ *//' | tr '\n' ' ')"
  if [ "${#code}" -ge 1023 ]; then
    echo "setup: the eval code is ${#code} bytes, longer than eval.php reads" >&2
    exit 1
  fi
  mw_script eval
  if [ -z "$TRACE" ]; then env "$@" "${MW[@]}" <<<"$code" > /dev/null; return; fi
  echo "run ${MW[*]}, environment $*" >&3
  echo stdin >&3
  echo "$code" >&3
  echo end >&3
}
FINDINGS_FILE=/var/www/data/mediawiki4s.findings
FINDINGS=""
# finding {kind} {detail}: records what the version lacks, once.
finding() {
  local line="$1"$'\t'"$2"
  case $'\n'"$FINDINGS" in *$'\n'"$line"$'\n'*) return ;; esac
  FINDINGS+="$line"$'\n'
}
# grants_for {grant,…}: sets GRANTS to the grants the version has, recording each one left out.
grants_for() {
  local grant all kept=()
  IFS=, read -ra all <<<"$1"
  for grant in "${all[@]}"; do
    if [ "$grant" = oversight ] && ! at_least 1.33; then
      finding grant-missing oversight
      continue
    fi
    kept+=("$grant")
  done
  GRANTS="$(IFS=,; echo "${kept[*]}")"
}
# create_bot_password {account} {grant,…} {password variable}: gives the account the bot password
# ExampleBot with those of the grants the version has.
create_bot_password() {
  local account="$1" password_var="$3" factory
  grants_for "$2"
  if at_least 1.35; then
    # createBotPassword echoes the password on success; keep it out of the output of up.
    mw createBotPassword --appid ExampleBot --grants "$GRANTS" "$account" "${!password_var}" \
      > /dev/null
    return
  fi
  # Before 1.35 there is no createBotPassword: eval.php does what it does. The password reaches
  # the code through the environment, never its text or a command line.
  if at_least 1.32; then
    factory='$f = new PasswordFactory($wgPasswordConfig, $wgPasswordDefault);'
  else
    factory='$f = new PasswordFactory(); $f->init(RequestContext::getMain()->getConfig());'
  fi
  export_var MEDIAWIKI4S_BP_PASSWORD "${!password_var}"
  {
    printf 'try { %s\n' "$factory"
    # save gives a bool, or a Status where its length checks were backported (the head of 1.31).
    cat <<'PHP'
  $bp = BotPassword::newUnsaved(['username' => getenv('MEDIAWIKI4S_BP_ACCOUNT'),
    'appId' => getenv('MEDIAWIKI4S_BP_APPID'),
    'grants' => explode(',', getenv('MEDIAWIKI4S_BP_GRANTS'))]);
  if ($bp === null) { fwrite(STDERR, "setup: no account for the bot password\n"); exit(1); }
  $saved = $bp->save('insert', $f->newFromPlaintext(getenv('MEDIAWIKI4S_BP_PASSWORD')));
  if (!($saved instanceof Status ? $saved->isGood() : $saved)) {
    fwrite(STDERR, "setup: the bot password was not saved\n"); exit(1); }
} catch (Exception $e) {
  fwrite(STDERR, 'setup: ' . get_class($e) . ': ' . $e->getMessage() . "\n"); exit(1); }
PHP
  } | eval_php MEDIAWIKI4S_BP_ACCOUNT="$account" MEDIAWIKI4S_BP_APPID=ExampleBot \
    MEDIAWIKI4S_BP_GRANTS="$GRANTS"
  unset_var MEDIAWIKI4S_BP_PASSWORD
  finding botpassword-made-by-eval "$account"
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
ORACLE_PARTIAL_PASSWORD="$(secret)"
SERVER_OPTION=(--server="${MEDIAWIKI4S_SERVER:?}")
SERVER_SETTING=""
if at_least 1.32 && ! at_least 1.34; then
  case "$MEDIAWIKI4S_SERVER" in
    *"'"* | *'\'*)
      echo "setup: the server $MEDIAWIKI4S_SERVER cannot go in LocalSettings.php" >&2
      exit 1
      ;;
  esac
  SERVER_OPTION=()
  SERVER_SETTING="\$wgServer = '$MEDIAWIKI4S_SERVER';"
fi
# Passwords go on command lines, visible to local users for a moment: accepted for a disposable
# loopback wiki (createBotPassword has no file option).
mw install --dbtype=sqlite --dbpath=/var/www/data \
  "${SERVER_OPTION[@]}" --scriptpath="" --lang=en --pass="$ADMIN_PASSWORD" \
  "$SITENAME" ExampleAdmin
append_to LocalSettings.php <<'PHP'
$wgEnableUploads = true;
// The popular bot's cards are SVG files, which MediaWiki takes only when allowed.
$wgFileExtensions[] = 'svg';
$wgPasswordAttemptThrottle = [];
// The suppression rights of an oversighter in the group `suppress`, stock from MediaWiki 1.34;
// set here on every version, with `deletedhistory` and `deletedtext` beyond the stock rights.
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
// The response oracle watches a page until a date (MediaWiki 1.35 and later; others ignore it).
$wgWatchlistExpiry = true;
PHP
if [ -n "$SERVER_SETTING" ]; then echo "$SERVER_SETTING" | append_to LocalSettings.php; fi
mw createAndPromote --force --custom-groups suppress ExampleAdmin > /dev/null
create_bot_password ExampleAdmin \
  basic,highvolume,editpage,createeditmovepage,uploadfile,uploadeditmovefile,blockusers,viewdeleted,delete,protect,oversight \
  BOT_PASSWORD
# An account without rights (the vandal) and a sysop (the patroller), each with a bot password; the
# patroller's also has `patrol`, so the response oracle's sysop reader may ask for patrol flags, and
# the two of its own watchlist, on which the oracle puts pages.
mw createAndPromote --force ExampleVandal "$VANDAL_PASSWORD" > /dev/null
mw createAndPromote --force --sysop ExamplePatroller "$PATROLLER_PASSWORD" > /dev/null
for account in Vandal Patroller; do
  password_var="${account^^}_PASSWORD"
  grants=basic,editpage,createeditmovepage,delete
  if [ "$account" = Patroller ]; then grants="$grants,patrol,viewmywatchlist,editmywatchlist"; fi
  create_bot_password "Example$account" "$grants" "$password_var"
done
# The response oracle's own accounts: one that edits, one it blocks, one it blocks with the name
# hidden and one it blocks partially; no other spec uses them. They are in the group `oracle`
# (`noratelimit`), which their bot passwords carry through `highvolume`.
for account in Oracle OracleBlocked OracleHidden OraclePartial; do
  case "$account" in
    Oracle) password_var=ORACLE_PASSWORD ;;
    OracleBlocked) password_var=ORACLE_BLOCKED_PASSWORD ;;
    OracleHidden) password_var=ORACLE_HIDDEN_PASSWORD ;;
    OraclePartial) password_var=ORACLE_PARTIAL_PASSWORD ;;
  esac
  mw createAndPromote --force --custom-groups oracle "Example$account" "${!password_var}" \
    > /dev/null
  create_bot_password "Example$account" basic,highvolume,editpage,createeditmovepage "$password_var"
done
# Two language prefixes (stock interwiki.list has none), so [[de:…]] and [[fr:…]] are language links
# ($wgInterwikiMagic): not local, not transcludable. sql's --status reads SQLite's affected rows as 0,
# so the rows are counted afterwards instead, where sql has --json (1.31).
mw sql --query "INSERT INTO interwiki
  (iw_prefix, iw_url, iw_api, iw_wikiid, iw_local, iw_trans) VALUES
  ('de', 'https://de.example.org/wiki/\$1', '', '', 0, 0),
  ('fr', 'https://fr.example.org/wiki/\$1', '', '', 0, 0)" > /dev/null
if at_least 1.31; then
  mw sql --json --query "SELECT COUNT(*) AS n FROM interwiki
  WHERE iw_prefix IN ('de', 'fr') AND iw_local = 0 AND iw_trans = 0" | grep -q '"n": "2"' ||
    { echo "setup: the interwiki rows de and fr are missing" >&2; exit 1; }
else
  finding check-skipped interwiki-rows
fi
run chown -R www-data:www-data /var/www/data images cache
run umask 077
# Before the environment file, whose presence ends a later run at once.
if [ -n "$FINDINGS" ]; then printf '%s' "$FINDINGS" | write_file "$FINDINGS_FILE"; fi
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
export MEDIAWIKI4S_CONTAINER_ORACLE_PARTIAL_USER${S}=ExampleOraclePartial@ExampleBot
export MEDIAWIKI4S_CONTAINER_ORACLE_PARTIAL_PASSWORD${S}=${ORACLE_PARTIAL_PASSWORD}
EOF
