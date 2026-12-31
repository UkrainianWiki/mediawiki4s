#!/usr/bin/env bash
# Fills one server of docker/replicas/compose.yml, inside its container, once:
#   bash setup.sh main|links < {the password of the account replica}
# Both servers get the tables, views and rows of both wikis. Then `main` loses the links tables of
# commonswiki, and `links` all but these, page and redirect. The views that views.sql has of main's
# lost tables (linktarget, categorylinks, templatelinks) stay and are broken, as on the replicas
# (error 1356); any other table that a server lacks is not there at all (error 1146).
set -euo pipefail

# Commons' tables on a host of their own: Host.LinksTables of mediawiki4s-replicas.
LINKS_TABLES="linktarget externallinks pagelinks templatelinks categorylinks collation imagelinks globalimagelinks iwlinks existencelinks langlinks"

SERVER="${1:-}"
case "$SERVER" in
  main | links) ;;
  *)
    echo "usage: setup.sh main|links" >&2
    exit 2
    ;;
esac
read -r PASSWORD

sql() { mariadb --protocol=socket --user=root --default-character-set=utf8mb4 --batch --skip-column-names "$@"; }

for db in ukwiki commonswiki; do
  sql -e "CREATE DATABASE $db; CREATE DATABASE ${db}_p"
  sql "$db" < /replicas/tables.sql
  sql "$db" < /replicas/pageassessments-tables.sql
  sed "s/{db}/$db/g" /replicas/views.sql | sql
done
sql < /replicas/rows.sql

# Commons has no PageAssessments, so neither its tables nor their views.
for table in page_assessments page_assessments_projects; do
  sql -e "DROP VIEW commonswiki_p.$table; DROP TABLE commonswiki.$table"
done

# heartbeat_p tells how far the copy is behind. Each server has its own lag here, so that a test can
# tell which one it asked, and main has two sources, of which the greater counts.
sql <<'SQL'
CREATE DATABASE heartbeat_p;
CREATE TABLE heartbeat_p.heartbeat (
  shard VARBINARY(10) NOT NULL,
  last_updated VARBINARY(26) NOT NULL,
  lag DECIMAL(24, 4) NOT NULL
);
SQL
if [ "$SERVER" = main ]; then
  sql -e "INSERT INTO heartbeat_p.heartbeat VALUES
    ('s1', '2026-01-01T00:00:00.000000', 0.5), ('s4', '2026-01-01T00:00:00.000000', 2.25)"
  for table in $LINKS_TABLES; do sql commonswiki -e "DROP TABLE IF EXISTS $table"; done
else
  sql -e "INSERT INTO heartbeat_p.heartbeat VALUES ('s4', '2026-01-01T00:00:00.000000', 7)"
  sql -e "DROP DATABASE ukwiki; DROP DATABASE ukwiki_p"
  kept=" page redirect $LINKS_TABLES "
  sql -e "SELECT table_schema, IF(table_type = 'VIEW', 'VIEW', 'TABLE'), table_name
    FROM information_schema.tables WHERE table_schema IN ('commonswiki', 'commonswiki_p')" |
    while read -r schema kind table; do
      if [[ "$kept" != *" $table "* ]]; then echo "DROP $kind $schema.$table;"; fi
    done | sql
fi

# The account of the tests: of the wikis the views alone (heartbeat_p ends in _p too), and as many
# connections as the replicas allow.
sql <<SQL
CREATE USER replica@'%' IDENTIFIED BY '$PASSWORD' WITH MAX_USER_CONNECTIONS 10;
GRANT SELECT ON \`%\\_p\`.* TO replica@'%';
SQL

# main also stands for ToolsDB: the account has a database of its own there, named as a tool's.
if [ "$SERVER" = main ]; then
  sql <<'SQL'
CREATE DATABASE replica__example CHARACTER SET utf8mb4;
GRANT ALL ON `replica\_\_%`.* TO replica@'%';
SQL
fi

# Last, since `replica-container.sh env` reads the file and takes a server without it as not set up.
umask 077
echo "$PASSWORD" > /root/replica.password
