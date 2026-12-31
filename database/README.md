# mediawiki4s-replicas

[How to depend on it](../README.md#install).

## The wiki replicas

`mediawiki4s-replicas` reads the [wiki replicas](https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas), Wikimedia's live copies of every wiki's database, which show what anybody may see: hidden and deleted things are left out or empty. They can be reached from [Toolforge](https://wikitech.wikimedia.org/wiki/Help:Toolforge), or from your own machine through an SSH tunnel, with a Toolforge account. `read` gives the columns you select of a table that the [database dumps](../dumps/README.md#database-dumps) have too, as the same typed rows, but as the wiki is now. It is blocking code, as the dumps' is.

```scala
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.dumps.tables.PageTable
import ua.org.wikimedia.mediawiki4s.replicas.Replicas

val wiki = Replicas.fromEnv().within(10.minutes).wiki("uk.wikiquote")
println(s"the copy is ${wiki.lag.toSeconds} s behind the wiki")

val fields = PageTable.namespace ++ PageTable.title ++ PageTable.isRedirect
val pages = wiki.read(PageTable)(fields)
pages.take(10).foreach(page => println(s"${page.namespace.value}: ${page.title}"))
val redirects = pages.foldLeft(0)((sum, page) => if page.isRedirect then sum + 1 else sum)
println(s"$redirects redirects")
```

Lookups answer the common questions about pages, revisions, tags, accounts, categories, templates, files and the pages of a wiki's projects in the library's types:

```scala
import java.time.Instant
import ua.org.wikimedia.mediawiki4s.replicas.Replicas
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, FileName, Namespace, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserName

val replicas = Replicas.fromEnv()
val wiki = replicas.wiki("uk.wikiquote")
val from = Instant.parse("2026-01-01T00:00:00Z")
val until = Instant.parse("2026-02-01T00:00:00Z")

val pages = wiki.pagesByTitle(Seq(Title(Namespace.Main, TitleText("Example page"))))
val first = wiki.firstRevisions(pages.values.map(_.id).toSeq)
first.foreach((page, revision) => println(s"$page began at ${revision.record.timestamp}"))

val edits = wiki.revisionsBy(Seq(UserName("ExampleUser")), from, until).toVector
val deltas = edits.flatMap(_.delta)
println(s"${edits.size} edits, ${deltas.sum} bytes in the ${deltas.size} whose change is known")
val reverted = wiki.tagsOf(edits.map(_.record.revId)).values.count(_.contains("mw-reverted"))
println(s"$reverted of them were reverted")
val tagged = wiki.revisionsMentioning("#example", from, until).toVector
println(s"${tagged.size} edits with the hashtag")

val members = wiki.categoryMembers(CategoryName("Example category"), Namespace.Main).toVector
val template = Title(Namespace.Template, TitleText("Example"))
val withTemplate = wiki.embeddedIn(template).foreach(_ => ())
println(s"${members.size} articles in the category, $withTemplate pages with the template")

val commons = replicas.wiki("commons.wikimedia")
val files = commons.uploads(Seq(FileName("Example.jpg")))
files.values.flatMap(_.first).flatMap(_.contributor).foreach(who => println(s"first by $who"))
```

- **Lookups.** `pages`, `pagesByTitle`, `accounts`, `accountsById`, `tagsOf`, `firstRevisions` and `uploads` give a `Map`, in which what was not found has no entry. `revisionsOf` (of pages), `revisionsBy` (by accounts, addresses or imported authors) and `revisionsMentioning` (a text in the summary, in any case) give `Rows` of the revisions from the first instant on and before the second. The last reads every revision of the period, so ask it for months, not for years. `categoryMembers` and `embeddedIn` (the pages with a template) give `Rows` of `Page`s, of all namespaces or of the one you name. A list can have any length: it goes out 500 values at a time.
- **Projects' ratings.** `pagesOfProject("Chess")` gives `Rows` of the pages of every namespace that the project has rated, each an `AssessedPage`: the page, the project's words for its quality and its importance, and its Wikidata item. The name is written as the wiki writes it. Only wikis with the extension [PageAssessments](https://www.mediawiki.org/wiki/Extension:PageAssessments), such as the English Wikipedia, have these ratings; on any other the lookup fails with `ReplicaError.NoTable`.
- **Redirects.** `embeddedIn` finds also the pages that call the template by the name of a redirect to it. A category has only the pages whose text, or a template in it, names it, not those that name a redirect to it. Asking either lookup by a redirect's name is not turned into asking for its target.
- **Revisions.** A `Revision` has the shared `record.RevisionRecord` and its `parent`, so `delta`, the change in bytes, needs no second question; it is `None` where a length is not known. A hidden user is `Contributor.Hidden`, a hidden summary or length `None`. The replicas have no page text.
- **Files.** `uploads` gives a `record.FileSummary` of each file: its first and its latest version, how many there are, and its page's id. Deleted versions are missing without a sign: of a file that was deleted and uploaded again, the first version is the new upload. A hidden version is counted. It lacks its size, dimensions and hash when its file is hidden; a hidden summary is `None`, a hidden uploader `Contributor.Hidden`. Ask Commons for Commons' files: another wiki has only its own.
- **When a program can do without them.** `Access.found(env, home)` tells whether the replicas can be reached from where the program runs: through the tunnel that is described, else on Toolforge with an account, else `None`. A tunnel that does not read or has no account is an error.
- **Rows.** `read` and the lookups that give `Rows` ask nothing yet. Each `foreach`, `foldLeft`, `take` or `toVector` of the `Rows` opens a connection, asks and closes it. `take` stops without reading the rest; the others read the whole answer, which for `read` is the whole table, so for a large wiki use the dumps. The order of the rows is not promised.
- **Connections.** There is no pool: Wikimedia [does not allow one](https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas) that keeps unused connections open. The lookups of one `Replicas` have at most 4 connections open at once, and more lookups wait; make one `Replicas` and ask it for each wiki, since every other has 4 of its own and the account has 10 in all. A lookup inside another on the same thread does not wait and is open beyond the 4. The connections of your own data sources are not counted. `within` sets a time limit for each query. Set one: only then is a dead network noticed, half a minute after the limit, as `ReplicaError.Lost`; without a limit such a lookup may wait for hours.
- **Commons.** Its links tables, such as `categorylinks`, are [on a host of their own](https://wikitech.wikimedia.org/wiki/News/2026_Commons_links_tables_database_split); `read` picks the host by the table, and `categoryMembers` and `embeddedIn` ask that host.
- **Your own SQL.** `wiki.dataSource` and `wiki.linksDataSource` are plain `javax.sql.DataSource`s for any library over JDBC.
- **Errors.** The lookups, `read`, `lag` and `linksLag` fail with a `ReplicaError`, which names hosts, tables and columns, never a value, the account or the SQL. A data source's connection that cannot be opened is an `SQLException` with a `ReplicaError` as its cause, and holds none of these either. The errors of your own SQL are the driver's own `SQLException`s: their messages may hold the SQL, values and the account's name, so do not publish them.

**The account** is taken from the variables `TOOL_REPLICA_USER` and `TOOL_REPLICA_PASSWORD`, else from the file `replica.my.cnf` in `$TOOL_DATA_DIR` or the home folder, where [Toolforge puts it](https://wikitech.wikimedia.org/wiki/Help:Toolforge/Database). Never copy `replica.my.cnf`, or the name and password in it, into code or a repository.

**The driver logs refused logins.** MariaDB's driver writes the text of each error of the server to the console, and for a refused login that text holds the account's name. Run the JVM with `-Dmariadb.logging.disable=true` to stop it, or have `slf4j` in your program and configure it: the driver then logs there.

**Through a tunnel**, open one port for each host you need, and name the ports in `MEDIAWIKI4S_REPLICA_TUNNEL`:

```sh
ssh -N -o ServerAliveInterval=30 {shell-name}@login.toolforge.org \
  -L 3307:ukwikiquote.analytics.db.svc.wikimedia.cloud:3306 \
  -L 3308:tools.db.svc.wikimedia.cloud:3306

export MEDIAWIKI4S_REPLICA_TUNNEL=ukwikiquote=3307,toolsdb=3308
```

`ServerAliveInterval` lets `ssh` notice that the network is gone and end, and the connections through it end too. A wiki's host is named by its database; that of Commons' links tables is `links.commonswiki`. A host that has no port fails with the `-L` option it needs. Without the variable the replicas are asked by their own names, which works on Toolforge only.

**A check against the real replicas.** The tests tagged `Replica` run the lookups through such a tunnel, each on `ukwiki` or on `commonswiki` (the lag and `categoryMembers` on both, `pagesOfProject` on `enwiki`), and compare the answers with the API's; `revisionsMentioning`, which the API has no like of, is only timed. What changed on the wiki meanwhile is left out and counted, and a test fails when too little is left to compare. They print counts, times, ids and names of fields, never a title or a user's name. From a clone of this repository, with the account as above:

```sh
ssh -N -o ServerAliveInterval=30 {shell-name}@login.toolforge.org \
  -L 3307:ukwiki.analytics.db.svc.wikimedia.cloud:3306 \
  -L 3308:commonswiki.analytics.db.svc.wikimedia.cloud:3306 \
  -L 3309:links.commonswiki.analytics.db.svc.wikimedia.cloud:3306 \
  -L 3310:enwiki.analytics.db.svc.wikimedia.cloud:3306

export MEDIAWIKI4S_REPLICA_TUNNEL=ukwiki=3307,commonswiki=3308,links.commonswiki=3309,enwiki=3310
MEDIAWIKI4S_REPLICA=1 sbt --server "replicas/testOnly *ReplicaLiveSpec"
```

All four ports are needed: without one every test is cancelled and says which is missing. `--server` starts an sbt of its own, since the server that a native client (`sbt --client`) talks to does not see these variables.

## A tool's own database

`ToolsDb` opens a database of your tool on [ToolsDB](https://wikitech.wikimedia.org/wiki/Help:Toolforge/ToolsDB), for any library over JDBC:

```scala
import scala.util.Using
import ua.org.wikimedia.mediawiki4s.replicas.ToolsDb

val notes = ToolsDb.fromEnv().dataSource("notes")
Using.resource(notes.getConnection) { connection =>
  Using.resource(connection.prepareStatement("INSERT INTO note (body) VALUES (?)")) { insert =>
    insert.setString(1, "Example")
    println(s"${insert.executeUpdate()} row written")
  }
}
```

The account is that of `TOOL_TOOLSDB_USER` and `TOOL_TOOLSDB_PASSWORD`, else of `replica.my.cnf`. The database's full name is [the account's name, `__` and yours](https://wikitech.wikimedia.org/wiki/Help:Toolforge/ToolsDB); `databaseName("notes")` gives it. Create the database once yourself, by [the steps of its help page](https://wikitech.wikimedia.org/wiki/Help:Toolforge/ToolsDB): on Toolforge's login host run `become {tool}`, then `sql tools`, and there `CREATE DATABASE {account}__notes;`, where `{account}` is the `user` of the tool's `replica.my.cnf`. Then create its tables. There is no pool here either: close each connection when its work is done.

A connection that cannot be opened is an `SQLException` with a `ReplicaError` as its cause. Every error of your SQL is the driver's own, whose message may hold the SQL, values and the account's name: do not publish it. When the database is missing or not yours, the driver also logs a text with its full name, and so the account's, unless its log is off (`-Dmariadb.logging.disable=true`).
