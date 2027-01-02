#!/usr/bin/env bash
# Installs the wiki that the made-up rows go through. Run in the container by scripts/binding-rows.sh.
# Its passwords are made here and are neither shown nor kept: nobody logs in to this wiki.
set -euo pipefail
cd /var/www/html
LOG=/tmp/install.log
secret() { php -r 'echo bin2hex(random_bytes(16));'; }
# quiet {what} {command…}: runs a command, whose output may name a password, and tells only that it failed.
quiet() {
  local what="$1"
  shift
  "$@" > "$LOG" 2>&1 || { echo "binding-rows: $what failed" >&2; exit 1; }
}
mkdir -p /var/www/data
quiet "the installation" php maintenance/run.php install --dbtype=sqlite --dbpath=/var/www/data \
  --server=http://example.org --scriptpath="" --lang=en --pass="$(secret)" ExampleWiki ExampleAdmin
echo "require '/rows/settings.php';" >> LocalSettings.php
quiet "the sysop" php maintenance/run.php createAndPromote --force --sysop ExampleSysop "$(secret)"
quiet "the suppressor" php maintenance/run.php createAndPromote --force --sysop \
  --custom-groups suppress ExampleSuppressor "$(secret)"
rm -f "$LOG"
cat > /usr/local/etc/php/conf.d/binding-rows.ini <<'INI'
auto_prepend_file=/rows/Counters.php
memory_limit=3G
opcache.enable_cli=1
INI
