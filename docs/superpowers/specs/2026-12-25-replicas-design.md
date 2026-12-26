# Wiki replicas and tools' own databases (design, 25 December 2026)

**Status:** approved by the owner, 25 December 2026. The measurements behind it are in
[the research note](../../research/2026-12-25-database-access-libraries.md).

In this document **decided** marks what the owner chose; everything else is the author's proposal,
open to correction at review. It replaces the paragraph "Database access" of
[the architecture design](2026-11-30-api-client-architecture-design.md), which left the choice of a
library open.

## Intent

Wikimedia keeps live copies of every wiki's database that tools may query: the
[wiki replicas](https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas). One query there answers what
takes the API many requests, such as the first uploader of 500 files, and what the dumps do not
publish: edits, users, summaries and logs. The library should offer them to its own bots (metrics,
popular, topics), to scalawiki's wlx statistics and to wlxjury, both on their way to this library,
and to other people's tools.

Tools also need tables of their own. wlxjury has them; others will (decided). That is the tool's code,
but opening the connection on Toolforge is the same work each time.

## Goals

- A caller asks a question in the library's types and never sees a host, a view or a namespace number.
- The same code runs on Toolforge and over an SSH tunnel. On a local MariaDB loaded from dumps it runs
  for what the dumps hold: typed tables, pages, categories and templates. They have no revisions,
  users, summaries or logs.
- The rules of the replicas (no pool, no idle connection, time limits, Commons' links on a host of
  their own) are kept in one place.
- An answer is everything the replica shows, or the lookup fails. What the replica itself leaves out
  (hidden and deleted things) each lookup's scaladoc names.
- A tool that wants to write its own SQL can, with the library it likes, over a plain connection.

## Non-goals

- Page text: the replicas do not have it. `core` reads it.
- An SQL library: `replicas` has no public `sql"…"` and no public fragments (decided).
- Async drivers: JDBC on virtual threads was as fast as R2DBC in the research note's test.
- DuckDB, loading dumps into a database, opening the SSH tunnel, migrations of a tool's own tables.
- One interface over API, dumps and replicas. Each bot already has an interface of its own for that.
- ScalikeJDBC: wlxjury uses it directly over the module's connections.

## Approaches

| | For | Against |
|---|---|---|
| **Plain JDBC, and Magnum as an optional module** (decided) | nobody gets a library they did not choose; typed tables and error texts stay ours | a small runner to maintain, two modules |
| Everything on ScalikeJDBC | mature, wlxjury knows it | 11 jars and a connection pool for every user |
| Everything on Magnum | one style, less code of ours | its types in our public API; its own number codecs read `NULL` as 0; 2.0.0 is seven weeks old |
| One source interface over API, dumps and replicas | tools switch source freely | large, and the sources differ in what they can answer |

## The modules

A group `database/`, laid out as `dumps/` and `tables/` are:

| Project | Artifact and package | Depends on |
|---|---|---|
| `replicas` (`database/replicas`) | `mediawiki4s-replicas`, `replicas` | `dumpsCore` (the typed tables, a wiki's database name), MariaDB Connector/J 3.5.x |
| `magnum` (`database/magnum`) | `mediawiki4s-magnum`, `magnum` | `replicas`, Magnum 2.x |

`replicas` is written in direct style, as `dumps` is: calls block, and a caller with an effect library
runs them on its blocking pool or on virtual threads. Driver 4.0.0 asks for TLS by default, and a
connection with TLS failed on the replicas (error 2026), so the module stays on 3.5.x without it there;
over a tunnel SSH encrypts.

## What a caller writes

A sketch, not compiled:

```scala
val replicas = Replicas.fromEnv()
val commons = replicas.wiki("commons.wikimedia")
val uk = replicas.wiki("uk.wikipedia")

commons.categoryMembers(CategoryName("Example files"), Namespace.File).foreach(page => …)
commons.uploads(files)                    // Map[FileName, FileSummary]: first and latest version
uk.firstRevisions(pageIds)                // Map[PageId, Revision]
uk.revisionsOf(pageIds, from, until).toVector
uk.read(PageTable)(PageTable.id ++ PageTable.title).foreach(row => …)
```

`wiki` takes a wiki's id as `DatabaseDumps.database` does (`uk.wikipedia`) or the database's name
(`ukwiki`). The name may come from a tool's user and becomes a part of a server's name, so one whose
database would have anything but `a` to `z`, digits and `_` in its name is refused before anything opens.
The other parts of the driver's address are checked too: the host, the port and the database, whose
suffix or account the caller gives. No message repeats what was refused.

**`Rows[A]`** is what a lookup of unknown size gives. Nothing runs until `foreach` (which gives the
count), `foldLeft`, `take(n)` or `toVector` is called, and each call asks again; `map` gives other
`Rows` and asks nothing. A lookup keyed by a list gives a `Map`; a key without an entry was not found.

**Order** is not promised: long lists go out in parts. A caller that needs one sorts.

**What was not found:** `Rows` cannot tell that a page or an account of the list does not exist; it has
no rows of it. A caller that has to know asks `pages` or `accounts`, whose `Map`s show it.

**Types of the module's own:** `Page`, `Account` and `Revision`, each with a pure `toRecord` to the shared
`record.PageRecord`, `AccountRecord` and `RevisionRecord` (decided), as the API's bindings have, so that a
tool handles an answer the same way whatever its source. `uploads` gives a shared type already. The
published records of `model` stay as they are.

**Titles** are `title.Title` (namespace and text), which is what the database holds. Writing the
prefix in the wiki's language needs a `TitleCodec`, which the caller has from `wiki.site` or a dump.

## Connections

`Access` says how a host is reached and with which account:

| | Hosts | Account |
|---|---|---|
| `Access.Toolforge` | `{name}.{cluster}.db.svc.wikimedia.cloud:3306` | `TOOL_REPLICA_USER` and `TOOL_REPLICA_PASSWORD`, else `replica.my.cnf` in `$TOOL_DATA_DIR` or the home folder |
| `Access.Tunnel` | `127.0.0.1` with a port for each host name | the same |
| `Access.Server` | one address for every name | given by the caller |

**TLS** is off on Toolforge, where the replicas refused it, and through a tunnel, which SSH encrypts;
`ToolsDb` has it off too. For a server of one's own the caller chooses, without a default: `Tls.Off`, for
a server on the same machine or on a network one trusts, or `Tls.Verified` (the driver's `verify-full`),
which needs a certificate for the host's name that the JVM's trust store holds. The module names that
store to the driver: without a name Connector/J 3.5.3 logs in on an unknown certificate first and checks
it by the password afterwards, when it may have sent the password in clear. An empty
`javax.net.ssl.trustStore` counts as none given, and the driver's fallback is turned off as well.

The database is `{name}_p`, on a server of one's own `{name}` and the suffix that the caller gives, which
may be empty.

- `Replicas.fromEnv()` is a tunnel when `MEDIAWIKI4S_REPLICA_TUNNEL` is set
  (`ukwiki=3307,commonswiki=3308,links.commonswiki=3309`), else Toolforge. A host without a port in
  the tunnel fails and names the `-L` option it needs.
- `Cluster.Analytics` is the default, `Cluster.Web` for a page that somebody waits for.
- **Commons' links:** the tables of
  [the split](https://wikitech.wikimedia.org/wiki/News/2026_Commons_links_tables_database_split) are
  asked of `links.commonswiki` (and `links.testcommonswiki`). `page` and `redirect` are on both hosts,
  so a lookup of links joins them there. On the main host the views of the links tables are still named but
  broken (error 1356), which reads as `NoTable`. Which tables live there is one list in the module.
- **No pool.** A run of a lookup opens one connection, uses it for all its queries and closes it. Each
  lookup asks one host only.
- **How many at once:** a `Replicas` lets 4 connections be open; the rest wait. The replicas
  allow an account 10 (`max_user_connections`), over all its programs; the number is a setting.
- **A lookup inside the `foreach` of another**, on the same thread, goes through without waiting, else
  threads that each hold one connection could wait for each other for ever. Lookups that such a
  `foreach` starts on other threads do wait; the scaladoc says to collect a batch first.
- **Stopping early:** when the caller stops before the last row, or fails, the connection is aborted
  and the statement left open. In Connector/J 3.5.3 closing the statement reads the rest of the answer
  (about 2 s of 3,000,000 rows, against 0.05 s); closing or aborting the connection does not.
- **Time limit:** the cluster's own by default (3 hours, 5 minutes), a shorter one by
  `replicas.within(duration)`, sent as `max_statement_time`.
- **A dead network:** the server's limit does not help when its answer cannot come. So with a limit of
  `within` the driver waits for the server 30 s longer than that at each read (JDBC's network timeout),
  and the lookup then fails as `Lost`. A caller that is slow to take the rows is not cut off by it, since
  nothing is read meanwhile. Without a limit a connection that dies silently is not noticed and may hold a
  lookup and its permit for hours. The scaladoc says so and recommends `within`, and for a tunnel ssh's
  `ServerAliveInterval`.
- Each session is read only, with `time_zone = '+00:00'`, since a `TIMESTAMP` column is given in the
  session's zone. The lookups set the fetch size, so an answer is never held whole.
- **A slow `foreach`:** the server gives up on a caller that does not read for 60 s
  (`net_write_timeout`); the session raises it to 10 minutes. The scaladoc says to do slow work after
  the lookup, on a collected batch.
- The servers' character set is `binary`, so the session names `utf8mb4`, and a search in any case
  converts the text first.
- An interrupt ends a query at once on a virtual thread; on a platform thread the driver waits for
  the server, so there the time limit is the bound. The scaladoc says so.

`wiki.dataSource` and `wiki.linksDataSource` are plain `javax.sql.DataSource`s with these settings,
for a caller's own SQL, but for the fetch size, which is the caller's to set on a statement. They do not
count toward the 4, and the caller closes what it opens.

**ToolsDB.** `ToolsDb.fromEnv().dataSource(name)` opens a tool's own database
([help](https://wikitech.wikimedia.org/wiki/Help:Toolforge/ToolsDB)): the host
`tools.db.svc.wikimedia.cloud`, the account of `TOOL_TOOLSDB_USER` and `TOOL_TOOLSDB_PASSWORD`, the
database `{user}__{name}`, no pool. Its sessions may write. Any library takes it: Magnum, ScalikeJDBC, Flyway. A tunnel's port
for it is `toolsdb=` in the same variable.

## The lookups

The first version has what the metrics bot and the wlx statistics need.

| Lookup | Gives | Host |
|---|---|---|
| `pages(ids)`, `pagesByTitle(titles)` | `Map` to a `Page`: id, title, redirect or not, length, latest revision | main |
| `firstRevisions(pages)` | `Map[PageId, Revision]`, the earliest by time, then id | main |
| `revisionsOf(pages, from, until)` | `Rows[Revision]` | main |
| `revisionsBy(users, from, until)` | `Rows[Revision]` | main |
| `revisionsMentioning(text, from, until)` | `Rows[Revision]` whose summary holds the text, in any case | main |
| `tagsOf(revisions)` | `Map[RevisionId, Set[String]]`, such as `mw-reverted` | main |
| `accounts(names)`, `accountsById(ids)` | `Map` to an `Account`: id, name, registration, edit count, temporary or not, groups | main |
| `categoryMembers(category)`, also with a namespace | `Rows[Page]` | links |
| `embeddedIn(page)`, mostly a template, also with a namespace | `Rows[Page]` | links |
| `uploads(files)` | `Map[FileName, FileSummary]`: the first and the latest version and their count | main |
| `lag`, `linksLag` | how far the copy is behind the wiki, from `heartbeat_p`; on Commons the links have their own | main, links |

- **`Revision`** holds a `record.RevisionRecord` and its `parent`: `First` (it has none), `Known(id,
  bytes)`, or `Unreadable` (deleted, hidden, without a length, or not recorded). So a change in size
  needs no second question. The record's text, hash and content model are `None`.
- **What is hidden** is what `rev_deleted` says, and the record's `Visibility` repeats it: a hidden user
  is `Contributor.Hidden`, a hidden summary or length `None`. Old revisions may lack a length or a
  parent without being hidden; those are `None` and `Unreadable`, no error.
- **Whose name is shown:** a revision's user is read through `actor_revision`, the view made for it. A
  revision whose user has no row there is `Hidden`. Addresses and imported authors have rows.
- **`revisionsBy`** reads `revision_userindex` with `actor_revision`: `revision` cannot be searched by
  user quickly, nor the plain `actor` view by name
  ([why](https://wikitech.wikimedia.org/wiki/News/2019_Actor_storage_changes_on_the_Wiki_Replicas)).
  Revisions whose user is hidden are not found by it.
- **`uploads`** reads `file`, `filerevision` and what belongs to them (type, user, summary, page) in one
  query, on every wiki. A file that is deleted as a whole (`file_deleted`) is not found. It counts
  hidden versions too. In them a hidden user is `Hidden`, a hidden summary `None`, and of a version
  whose file is hidden the size, dimensions and hash are left out, although the view gives them. Only the version that `file_latest` names is without an archive name; an old one whose
  name the wiki lost has an empty one.
- **`embeddedIn` with a namespace** asks for `tl_from_namespace`, which has an index with the target,
  and for the page's own namespace. The wiki corrects the first by an update after a move, so until
  then a moved page is found in neither namespace.
- **`revisionsMentioning`** reads every revision of the period, since nothing indexes summaries. It
  suits months, not a wiki's whole history, and the scaladoc says so (30 days of `ukwiki`, with 8,308
  revisions found, took 3.8 s, the opening of the connection included). The caller matches whole words.
- **A period** is `from`, inclusive, to `until`, exclusive.
- **`tagsOf`** gives the public tags of deleted revisions too: MediaWiki keeps them, and the view shows
  them.
- **Deleted pages** and revisions are not in the other lookups. `archive` hides summaries, and the
  history files have what the metrics bot needs of them.
- **Lists** go out 500 at a time over one connection. An empty list asks nothing.
- **Titles in the database** have `_` for a space; the lookups turn them both ways.

**Typed tables.** `read(table)(fields)` gives the selected columns of one of the 34 generated tables of
`dumps` as `Rows` of the same named tuples, from whichever host has the table. A column the replica
lacks fails before the first row. Tables that only the replicas have (`revision`, `actor`, `logging`)
get generated objects when a caller needs more than the lookups; their schemas are already recorded.

## Inside

- `Sql`, private: a query's text and its values, joined with `++`. A value is only ever bound, a list
  as so many `?`. A column's name comes from the module's own tables, never from a caller's text.
- `ResultRow` reads a `ResultSet` as a `RowView`, the trait the typed tables read a dump's row by. Its
  `long` refuses `NULL`. `RowView` stays private to the library; the parts of `TableFields` that are
  private to `dumps` open to `mediawiki4s`.
- `ReplicaError`, sealed: `NoAccount` (no credentials found), `NoPort` (a host the tunnel lacks),
  `Unreachable` (no connection was opened and set up), `TimedOut`, `Lost` (the connection ended at
  any time after that, before the first row too, or was silent for too long under a limit), `NoTable` (on a
  server without the view, such as one loaded from dumps), `NoColumn`, `Unreadable` (a value that is
  not of its column's type) and `Refused` (the server's code and state). They name hosts,
  tables and columns, never a value, an account or the SQL, and do not carry the driver's exception as
  their cause, since its message may. The driver logs refused queries itself; the scaladoc tells
  how to turn that off for the whole JVM.
- Nothing is retried in this version. A read is safe to repeat, and `Lost` and `Unreachable` tell the
  caller when it helps.

## The Magnum module

Built with the first tool that needs its own tables or its own replica SQL, and unpublished until it
has been used for a while (decided in outline). It holds:

- `DbCodec`s of the library's ids, names and titles, which refuse `NULL`, and strict ones for `Long` and
  `Int`, which win over Magnum's when imported;
- `list(values)` for `IN (…)`;
- a codec that reads a selection of a typed table;
- `transactor` on a replica's wiki and on `ToolsDb`.

It repeats no lookup (decided). Its scaladoc names what differs from `replicas`: stopping early is slow,
errors are Magnum's and hold the SQL, and `insertReturning` fails on MariaDB, where `returningKeys` and
`RETURNING *` work.

## Dump files on Toolforge

Toolforge has the dumps as a read-only folder, `/public/dumps`
([help](https://wikitech.wikimedia.org/wiki/Help:Shared_storage)), so a tool there need not download
them (the owner's point). Downloading becomes one of two ways to reach a file:

- `DatabaseDumps`, `HistoryFiles` and `Dumps` (page views) also take a root folder in place of an
  address. They then list folders, read the files where they lie and ask nothing of the network.
- **One layout, the site's own** (the owner's idea), for the mounted folder, for downloads and for a
  folder filled by hand:

  ```
  {root}/ukwiki/20261201/dumpstatus.json
  {root}/ukwiki/20261201/ukwiki-20261201-page.sql.gz
  {root}/other/mediawiki_history/2026-11/ukwiki/2026-11.ukwiki.2025.tsv.bz2
  {root}/other/pageview_complete/…
  ```

  So one piece of code reads every folder, a downloaded folder is a part of the site's that can be
  copied to or from another place as it is, and database and history files share one root
  (`$XDG_CACHE_HOME/mediawiki4s/dumps`). It replaces the flat folders of `DumpStore`, `DumpFolder`
  and `HistoryStore`. Nothing is released yet, so the old names are not read any more; the files of
  one's own cache are moved once, by hand.
- **It is found by itself** (the owner's wish): `DumpSource.fromEnv()` gives the folder named by
  `MEDIAWIKI4S_DUMPS`, else `/public/dumps/public` when it is there, else the site. The three classes
  take a `DumpSource`, and the bots use `fromEnv`, so on Toolforge they read the mounted files without
  an option. `DumpSource.Site` and `DumpSource.Folder(path)` choose one outright.
- The source is chosen once, for a whole run, and a bot tells which it is. A file that is not in the
  folder is `NoFile`, whose text names the folder; it is never downloaded unasked instead.
- **A table made again by the site** has the old one's name, which the SHA-1 in our names told apart
  until now. In a folder of downloads the kept status says which file is there: when the site's new
  status gives a table another SHA-1, the old file is removed before the status is replaced. A file
  that no kept status describes is hashed once before it is used beside the site. Two mirrors no longer
  share one folder.
- From a mounted folder nothing is copied. What is computed from the files is still kept, in a folder
  the caller names: one wiki's page views, the picked edits, the category graph.
- In a folder that is only read, a table's size is compared with the run's status and its SHA-1 is
  not, since that reads the whole file once more; `verify = true` asks for it. The unfinished tables of
  a run are told by its status.

This touches `dumps`, `pageviews` and the bots that open them, not `replicas`, so it is a pull request
of its own that waits for nothing. The topics tool opens dumps too, so
its open branches land first or take the change with them. The mounted
folder has the site's layout and, on the day of the check, its newest runs of `ukwiki` and both history
versions.

**Built (2026-12-26)**, as above but for these points:

- `DumpSource.Site(root, keptIn)` has the folder of downloads with it, or none, and then a table is read
  as it streams; `DumpSource.Folder(root, verify)` has `verify`. `DumpSource.site(env)` and
  `DumpSource.folder(root)` are the usual ones. `DumpFolder` and `HistoryStore` stay as classes
  over the one layout; `DumpStore` is the library's own.
- A chosen folder that is not there any more is a `NoFile` that names it. `MEDIAWIKI4S_DUMPS` naming no folder
  is an error at once, and the site is not taken instead. `MEDIAWIKI4S_DUMPS=site` takes the site where a
  folder is mounted too (added on the owner's word after the first pull request).
- A page view file in a folder has no ETag, so its size, time of change and inode number tell whether what
  was computed from it still holds. The files of the history and the page views have no checksums at the
  site, so `verify` changes nothing for them.
- The popular bot streams the redirect tables from the site and keeps none; from a folder it reads them
  where they lie.
- The topics tool's `--folder` compares the SHA-1s, since such a folder is filled by hand. A graph made
  from the mounted folder is marked as made from unchecked files.
- The metrics bot passes over a version of the history files that lacks a year's file in a folder, takes
  an older whole one and says so.

Not established yet:

- a run in a Toolforge job: nothing was run there, only made-up folders in the tests;
- whether a version of the history files is ever seen in the mounted folder before all of it is copied.
  The metrics bot notices a year missing after the first one that is there; it does not notice
  the first years missing, a file still growing, or a file of a wiki split by month.

## Tests

- **Offline** (`sbt test`): the text and values of every lookup's queries, the choice of host, `Access`
  from made-up environments and files, errors without values, and the decoding of rows, over a small
  fake of the JDBC interfaces.
- **Container** (tagged `Container`, `scripts/replica-container.sh up | env | down`): two MariaDB 10.11
  servers on the loopback interface, a main and a links one, so that a join across them fails as it
  does at Wikimedia. The tables are made from MediaWiki's own `tables-generated.sql` and the views from
  Wikimedia's definitions, both recorded, `heartbeat_p` by hand, with made-up rows: hidden users,
  summaries and versions, Cyrillic titles, a page with merged history, a list over 500, an early stop
  and a time limit.
- **Live** (tagged `Replica`, by hand): each lookup against `ukwiki` or `commonswiki`, compared with the
  API's answer for the same pages, but for `revisionsMentioning`, which is only timed. It prints counts,
  times, ids and names of fields, never titles or users.
- **Recorded** by hand in `snapshots/replicas/`, each with its commit:
  [`maintain-views.yaml`](https://github.com/wikimedia/operations-puppet/blob/production/modules/profile/templates/wmcs/db/wikireplicas/maintain-views.yaml)
  (the views that hide something),
  [`tables-catalog.yaml`](https://github.com/wikimedia/operations-puppet/blob/production/modules/mediawiki/files/mariadb/tables-catalog.yaml)
  (which tables are public whole, `page` among them) and
  [`tables-generated.sql`](https://github.com/wikimedia/mediawiki/blob/master/sql/mysql/tables-generated.sql).

## Order of work

The plans: [the replicas](../plans/2026-12-25-replicas.md) and
[the dump files](../plans/2026-12-25-dump-sources.md).

1. **A check on the real replicas**: done on 25 December 2026, below.
2. `replicas`: connections, the runner, typed tables, `ToolsDb`, the container. Pull request 1 of the
   plan, built on 25 December 2026.
3. The lookups of pages, revisions, tags and accounts. Pull request 2 of the plan, built on
   25 December 2026.
4. The lookups of categories, templates and files. Pull request 3 of the plan, built on
   25 December 2026, with the live check, run in full once that day and again for templates and files
   (below).

Each of 2 to 4 is a pull request. The bots follow, each with a short design of its own: metrics first
(a source beside the history files), then popular's redirects; wlx takes the file lookups when it is
ported, and wlxjury after its move to Scala 3.

## What the check on the replicas showed

One run from Toolforge's login host on 25 December 2026, each query once and one at a time, so later
queries may have found their data in memory. MariaDB 10.11.20 on all three hosts, no lag, no time limit
set in the session.

| Query | Rows | Time |
|---|---|---|
| 500 pages by id | 500 | 22 ms |
| First revisions of 500 pages, a subquery a page (chosen) | 500 | 34 ms |
| The same with a window function, which reads every revision | 500 | 129 ms |
| All revisions of 500 pages with user, summary and parent | 17,290 | 1.9 s |
| 30 days of one account, by `actor_revision` (chosen) | 15,575 | 50 ms |
| The same by `actor_user` | 15,575 | 84 ms |
| Revisions with `#` in the summary, 1 day (compared by `CONVERT(comment_text USING utf8mb4) LIKE '%#%'`, simpler than the lookup's) | 313 | 0.2 s |
| The same, 30 days, compared the same way | 9,824 | 3.0 s |
| Tags of 500 revisions | 180 | 25 ms |
| Members of a Commons category, links host | 23,021 | 0.7 s |
| 500 files' versions with users, `file` and `filerevision` (chosen) | 965 | 0.4 s |
| The same by `image` and `oldimage`, two queries | 500 + 465 | 0.1 s + 0.2 s |

Both ways to a file's versions gave the same number. The newer tables were chosen for being one query
and for marking hidden versions of every kind.

The Java driver was tried on the same day through an SSH tunnel to `ukwiki`, with Connector/J 3.5.3,
`sslMode=disable` and the module's session settings: connected in 981 ms, and 100,000 page ids read in
993 ms.

### The lookups over an SSH tunnel

`ReplicaLiveSpec` ran on the same day through an SSH tunnel, with no lag. Each lookup opens a
connection of its own, so each time includes that, about 1 s.

| Lookup | Asked | Rows | Time |
|---|---|---|---|
| `pages` | 50 ids | 50 | 1.0 s |
| `pages` | 500 ids | 500 | 1.1 s |
| `pagesByTitle` | 50 titles | 50 | 1.0 s |
| `accounts` | 18 names | 18 | 1.0 s |
| `accounts` | 500 names | 500 | 1.2 s |
| `accountsById` | 18 ids | 18 | 1.0 s |
| `tagsOf` | 50 revisions | 14 | 1.0 s |
| `firstRevisions` | 50 pages | 50 | 1.3 s |
| `firstRevisions` | 500 pages | 500 | 1.7 s |
| `revisionsOf` | 50 pages, 1 day | 25 | 1.0 s |
| `revisionsOf` | 500 pages, all their time | 4,669 | 1.8 s |
| `revisionsBy` | 20 users, 1 day | 871 | 2.5 s |
| `revisionsMentioning` | `#`, 1 day | 1,550 | 1.5 s |
| `revisionsMentioning` | `#`, 30 days | 8,308 | 3.8 s |
| `categoryMembers` | 1 category of `ukwiki` | 4,845 | 1.0 s |
| `categoryMembers`, files | 1 category of Commons | 877 | 1.3 s |
| `embeddedIn` | 1 template | 53 | 1.1 s |
| `embeddedIn` with a namespace | 1 widely used template | 44,748 | 22.6 s, by the new query 2.4 s |
| `uploads` | 50 files | 50 | 1.7 s |
| `uploads` | 500 files | 500 | 2.4 s |

The times are of the first run, but for the 2.4 s, which is of a second run after two changes.

**`embeddedIn` with a namespace.** In the first run the query asked for the page's own namespace alone,
and the server began at the pages of the namespace. The new one begins at the links from the namespace.
The second run also asked both over one connection, new, old and new again:

| Query | Time | Key reads | Next reads |
|---|---|---|---|
| New | 1.4 s | 44,751 | 44,748 |
| Old | 1.2 s | 187,250 | 187,247 |
| New again | 0.5 s | 44,751 | 44,748 |

They gave the same pages, the new one with a quarter of the reads. The old query took 1.2 s here, so most
of the first run's 22.6 s was probably data that was not in the server's memory; that is a guess. A first
question about a widely used template may still take long.

**`uploads`.** The lookups that were compared agreed with the API in the first run but for one old
version of a file. The wiki has lost that version's file and its archive name: the API gives an empty
name and no hash. The lookup gave no name, as for a current version, and now gives the empty one. It
still gives the hash, which the table has; the comparison allows that for such a version alone. The second
run agreed.

## The bots' lookups by a list, on the replicas

Looked at on 26 December 2026, when `Users.byNames` and `WbGetEntities.byIds` began to take 500 values
from an account with `apihighlimits`. No bot reads the replicas for these yet. The bots are to run on
Toolforge too, where the metrics bot is the first to follow, by a design of its own (see "Order of work"); without
a Toolforge account they go on asking the API.

**Accounts by name** are `WikiReplica.accounts`, 500 names a query for everybody. Its `Account` has all
that the metrics bot asks of `list=users` (the id, the name, the registration and whether `bot` is among
the groups) and all that the oversight bot asks it for in `bots`. Two differences: a name is looked for as
it is, where the API writes its first letter as a capital, and an account that a block hides is not found.

**Wikidata's labels by an article's title**, which the popular bot asks of `wbgetentities`, are on the
replicas too, but no lookup offers them, and one query cannot give them. The sitelinks
(`wb_items_per_site`) are on `wikidatawiki`'s host; the terms (`wbt_…`) were moved in 2025 to a host of
their own, `termstore.wikidatawiki.{analytics,web}.db.svc.wikimedia.cloud`, and code has to do the join
(https://wikitech.wikimedia.org/wiki/News/2025_Wikidata_term_store_database_split,
https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas). By the columns of Wikibase's documentation
(https://doc.wikimedia.org/Wikibase/master/php/docs_storage_terms.html), not run on a replica:

```sql
-- on wikidatawiki: the items of the articles
SELECT ips_site_page, ips_item_id FROM wb_items_per_site
WHERE ips_site_id = 'ukwiki' AND ips_site_page IN (…);

-- on termstore.wikidatawiki: their labels (type 1) in a language
SELECT wbit_item_id, wbx_text FROM wbt_item_terms
JOIN wbt_term_in_lang ON wbit_term_in_lang_id = wbtl_id
JOIN wbt_text_in_lang ON wbtl_text_in_lang_id = wbxl_id
JOIN wbt_text ON wbxl_text_id = wbx_id
WHERE wbit_item_id IN (…) AND wbtl_type_id = 1 AND wbxl_language = 'uk';
```

The pages do not name the database on the terms' host. The bot asks for the few articles of its cards, one
request, so a lookup would gain it nothing; Wikimedia's own page advises `wbgetentities` as the more
stable source.

## Not established

- Why TLS failed: the script printed only the error's number.
- Whether `/public/dumps` is there in a Toolforge job's container.
- The memory a JVM tool needs in a Toolforge container.
