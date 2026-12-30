# database

`mediawiki4s-replicas` (`replicas/`, package `replicas`), under the unpublished aggregate `database`: Wikimedia's wiki replicas and a tool's own database on Toolforge ([README](README.md), [the design](../docs/superpowers/specs/2026-12-25-replicas-design.md)). Plain JDBC (MariaDB Connector/J) in direct style, without a pool, on `core` and `dumpsCore`, whose `tables` it reads.

**An agent never asks Wikimedia's own replicas,** and neither does CI: see [Tests](#tests).

## Reaching a host

- `Access` is Toolforge, a tunnel with a local port for each host, or a server of one's own, the only one with TLS. `Access.fromEnv` reads it from the environment, and the account from there or from `replica.my.cnf`.
- A wiki's name becomes a part of a server's name and may come from somebody's request: `Host.main` and `Address` refuse any other sign, with an `IllegalArgumentException` that does not repeat it.
- Commons' links tables are on a host of their own (`Host.LinksTables`).

## Rows and connections

- `Rows` asks at each call, over a connection of its own, holds no answer whole and promises no order.
- An early stop or a failure **aborts** the connection, since closing the statement would read the rest. An interrupt is an `InterruptedException` with the flag cleared.
- At most 4 connections are open at once. A lookup inside another on the same thread takes no permit, else the two could wait for each other.
- `within` gives each query a time limit; the driver waits 30 s longer and then fails as `Lost`. Without it a dead network is not noticed.

## A lookup

- A list goes out 500 values a query over one connection (`WikiReplica.listed`, or `streamed` for `Rows`); an empty one opens none.
- **A value is only ever bound** (`Sql`), and a row is read through `LookupRow`.
- The views decide what is shown: a user who cannot be read is `Contributor.Hidden`, a hidden summary or length `None`. What is missing without a sign is in the scaladoc of `WikiReplica` and goes there for a new lookup: deleted versions of a file, a page just moved for a template's pages in a namespace. The tags of deleted revisions are given.
- The lookups are on the main host, but `categoryMembers` and `embeddedIn` on the links host, which has `page` too, so that the whole query runs there.
- A period is `from` inclusive and `until` exclusive. `revisionsMentioning` reads every revision of it.

## Errors

- A `ReplicaError` names hosts, tables and columns, **never a value, an account or SQL**, and has no cause, since the driver's message may hold them.
- A connection of a data source that cannot be opened is an `SQLException` with a `ReplicaError` as its cause. The errors of a caller's own SQL are the driver's, and may hold all of these.
- The driver itself logs a refused login with the account's name, and a missing or forbidden database with its full name, unless the JVM runs with `-Dmariadb.logging.disable=true`.
- `ToolsDb.databaseName` is the one text that tells the account's name. A data source of `ToolsDb` may write; those of `WikiReplica` are read-only.

## Tests

- **The specs tagged `Replica` ask Wikimedia's own replicas and run only with `MEDIAWIKI4S_REPLICA=1`, by a person with a Toolforge account and a tunnel ([README](README.md#the-wiki-replicas)), never by an agent or CI.** Without the tunnel or the account they cancel, naming what is missing (`LiveReplicas`).
- `ReplicaLiveSpec` compares each lookup but `revisionsMentioning`, which it only times, with the API's answer (`WikiAnswers`, over core's bindings), so a new lookup needs its comparison: the fields are in `ComparedFields`, whose comments give the reason for each left out. It reads what differs once more, counts what it leaves out because the wiki changed meanwhile, fails when too little is left (`Comparison`), and tells ids, field names, counts and times, never a value.
- `DifferencesSpec` and `LiveReplicasSpec` test the comparison offline, and `WikiAnswersIntegrationSpec` (`Integration`) the API's half alone.
- The `Container` specs ask the two servers of `scripts/replica-container.sh` (`NeedsReplicaContainer` cancels without them): MediaWiki's tables and Wikimedia's own views. The views are recorded in `snapshots/replicas/`, and only `scripts/replica-views.py` writes `docker/replicas/views.sql` ([CONTRIBUTING.md](CONTRIBUTING.md#the-wiki-replicas-views)).
