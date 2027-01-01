# Database access: the wiki replicas and a tool's own tables

An investigation, not a design. The design that came of it is
[the wiki replicas and tools' own databases](../superpowers/specs/2026-12-25-replicas-design.md).
It follows the "Database access" part of
[the architecture design](../superpowers/specs/2026-11-30-api-client-architecture-design.md)
and [the addendum on other sources](../superpowers/specs/2026-11-30-sources-and-object-layer-addendum.md).

Measured on 2026-12-25 with Scala 3.9.0, Java 21, MariaDB 10.11.14 in a local container and MariaDB
Connector/J 3.5.3 (4.0.0 where said). Times are of one to three runs, some on a busy computer, and show
the order of size only. Nothing was run against a wiki replica or ToolsDB.

## 1. Two needs

| | Wiki replicas | A tool's own tables |
|---|---|---|
| Who | the metrics and popular bots, the wlx statistics, wlxjury, other people's tools | wlxjury today, other tools later |
| Work | reads only, a small set of lookups, some large reads | reads and writes, transactions, generated keys, batches, migrations |
| Schema | MediaWiki's, which the library already describes as typed tables | the tool's |
| Where the code lives | a published module | the tool |

They are always separate connections: the replicas and ToolsDB are different servers. So one
library for both is a convenience, not a need.

## 2. The replicas

From [Wiki Replicas](https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas),
[Toolforge databases](https://wikitech.wikimedia.org/wiki/Help:Toolforge/Database) and
[ToolsDB](https://wikitech.wikimedia.org/wiki/Help:Toolforge/ToolsDB):

- **Hosts:** `{wiki}.analytics.db.svc.wikimedia.cloud` (queries up to 3 hours) and `{wiki}.web.…`
  (5 minutes), the database `{wiki}_p`. From outside only through an SSH tunnel to
  `login.toolforge.org`, with a local port for each server.
- **Credentials:** `TOOL_REPLICA_USER` and `TOOL_REPLICA_PASSWORD` in a container, else
  `replica.my.cnf`; for ToolsDB `TOOL_TOOLSDB_USER` and `TOOL_TOOLSDB_PASSWORD`.
- **No connection pools and no idle connections**, on the replicas and on ToolsDB. A limit of
  connections per user is not stated there.
- **Commons' link tables are on a host of their own**, `links.commonswiki.analytics.…`, and were
  dropped from the main one on 2026-10-19
  ([the split](https://wikitech.wikimedia.org/wiki/News/2026_Commons_links_tables_database_split)).
  `page` and `redirect` are on both; links are joined with files or revisions by the client.
- **Indexes by user** need the views `revision_userindex` and `logging_userindex`. Page text is
  not there.

A local MariaDB loaded from the dumps can be read by the same client. It lacks what the dumps do not
publish: revisions, users, comments and logs.

## 3. The libraries

One lookup (a list of names, two joins, a subquery, `VARBINARY` names in Cyrillic) and one streamed
read of 3,000,000 rows with a heap of 96 MB. The first column is what each adds to the driver.

| Library | Adds | Result |
|---|---|---|
| plain JDBC | nothing | both work |
| [Magnum](https://github.com/AugustNagro/magnum) 2.0.0 | 1 jar, 0.6 MB | both work; a list needs a helper |
| [ScalikeJDBC](https://github.com/scalikejdbc/scalikejdbc) 4.3.5 | 11 jars, 3.2 MB, with commons-dbcp2 | both work |
| [Anorm](https://github.com/playframework/anorm) 3.1.0 | 3 jars, 1.3 MB | both work; `VARBINARY` read as bytes |
| [ScalaSql](https://github.com/com-lihaoyi/scalasql) 0.3.2 | 8 jars, 1.6 MB | `Values(…).contains` gives `VALUES ROW(…)`, which MariaDB refuses; works with `OR`s |
| [doobie](https://github.com/typelevel/doobie) 1.0.0-RC14 | 13 jars, 20 MB | both work; brings cats-effect and fs2 |
| [Slick](https://github.com/slick/slick) 4.0.0-RC2 | 12 jars, 19 MB | dependencies read only; brings cats-effect and fs2 |
| [r2dbc-mariadb](https://github.com/mariadb-corporation/mariadb-connector-r2dbc) 1.4.2 | 23 jars, 6.9 MB, in place of nothing | both work |

The streamed read took 1.6 to 4.0 s in single runs, too close and too few to choose by.

**R2DBC gains nothing here.** 100 queries of 0.5 s at once, each on a connection of its own, took
0.74 s with R2DBC and 0.60 to 0.88 s with JDBC on virtual threads (two carrier threads; drivers 3.5.3
and 4.0.0). It would suit an application that is reactive throughout.

**Driver 4.0.0** asks for TLS by default and refuses a server without it. Whether the replicas offer
it was not checked.

## 4. Plain JDBC and Magnum, for the replicas

The same slice of the module both ways, reading through the project's typed tables (`TableFields`
over a `RowView` of the `ResultSet`).

| | Plain JDBC | Magnum 2.0.0 |
|---|---|---|
| Code of our own | a runner of about 25 dense lines: interpolator, lists, binding, streaming, time limit, errors | an adapter of about 12: ids, lists, typed rows |
| Typed tables | direct | through a read-only codec, whose writing half can only throw |
| A list of 500 ids, an optional condition | work | work, with the list helper |
| `NULL` in a number | an error, as the typed tables need | **0, silently**, with its own codecs; `Option[Long]` is right |
| Time limit | `setQueryTimeout` | no setting; `SET SESSION max_statement_time` when a connection opens |
| Error text | what we choose | the SQL and the server's message; the values only when its logger is at `TRACE` |
| In the public API | nothing | its `DbCodec`, `Frag` and `DbCon`, unless hidden |

True of both, since it is the driver's doing:

- **Stopping a large read early is slow.** Taking 10 rows of 3,000,000 took 1.3 to 2.3 s, because
  closing reads the rest. Cancelling first did not help (1.5 to 1.6 s); `Connection.abort` did
  (0.03 to 0.05 s).
- **An interrupt stops a query only on a virtual thread** (0.53 s for an interrupt at 0.5 s). On a
  platform thread the query ran to its end, 4 s.
- The fetch size must be set, or the driver holds the whole answer in memory.

## 5. A tool's own tables

Insert with the new key, update and read again, a batch of 20,000 and a rollback.

| | Magnum 2.0.0 | ScalikeJDBC 4.3.5 |
|---|---|---|
| Results | all right but `insertReturning` | all right |
| The new key | `Repo.insertReturning` compiles and then **throws `UnsupportedOperationException`** with `MySqlDbType`; `returningKeys` and MariaDB's `RETURNING *` work | `updateAndReturnGeneratedKey` |
| Everyday SQL | `Repo` gives find, insert, update, delete and batches of a case class | written by hand, or by its ORM module |
| `NULL` in a number | 0, silently | an error (`UnexpectedNullValueException`) |
| Typed ids | a codec for each id type, checked by the compiler | `.value` and the constructor at each use |
| Transactions | the type `DbTx` tells a function needs one | a session, by default one of its own (`AutoSession`), which wlxjury is moving away from |
| Age | 2.0.0 of 2026-11-08; nearly all commits by one person | long in use, wlxjury has about 730 interpolated queries; last release 2025-08-16 |

Plain JDBC is no candidate here: writes, keys, batches, transactions and row mapping would turn the
small runner of section 4 into a library of its own. None of them does migrations; wlxjury uses
Flyway beside ScalikeJDBC.

## 6. Recommendation

1. **Replicas: plain JDBC** in the published module. The typed tables already map the rows, the
   `NULL` rule and the error text stay ours, and other people's tools get no library they did not
   choose.
2. **A caller's own SQL, on its own tables or on a replica: Magnum**, through an optional module that
   nobody else has to take, unpublished until it has been used for a while. Rules for its use: `Option`
   for every column that may be `NULL`, and `returningKeys` or `RETURNING *` in place of
   `insertReturning`.
3. **wlxjury keeps ScalikeJDBC** when it moves to Scala 3. Rewriting its queries buys nothing.
4. **Shared by both:** opening a connection on Toolforge (hosts, credentials, the tunnel's ports, no
   pool), for the replicas and for ToolsDB, as plain `java.sql` connections that any library takes.

The other sensible choice for 2 is ScalikeJDBC everywhere: one library to know, shared code with
wlxjury, a longer record on MariaDB, for more dependencies and more hand-written mapping.

## 7. Not established

- The libraries on the replicas themselves. The queries were tried there without them; the design has
  the results.
- Magnum under a long-running web application; the 2.x line is seven weeks old.
- Memory of a JVM tool in a Toolforge container.

## 8. Running it again

The code, its logs and a README are kept outside the repository, on the machine they were run on, in
`perf/2026-12-25-jdbc-libs/` of the project's cache folder (`$XDG_CACHE_HOME/mediawiki4s`, else
`~/.cache/mediawiki4s`): the libraries of section 3 at its top, sections 4 and 5 in `jdbc-vs-magnum/`,
whose `run.sh {checkout}` starts the database, runs the four programs and stops it.
