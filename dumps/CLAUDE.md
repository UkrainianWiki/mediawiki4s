# dumps

The dumps that Wikimedia publishes, read in direct style (blocking, no effect type). [README.md](README.md) tells how to use them. Each other module has its own `CLAUDE.md`; what holds for all is said here alone.

| Module | Package | What it reads |
|---|---|---|
| `dumpsCore` (`core`) | `dumps` | the SQL tables, and what all share: `DumpSource`, `Http` |
| [`dumpsCategories`](categories/CLAUDE.md) | `dumps.categories` | the category graph, from the tables |
| [`dumpsHistory`](history/CLAUDE.md) | `dumps.history` | every edit, without its text |
| [`dumpsPages`](pages/CLAUDE.md) | `dumps.pages` | the newest text of every page |
| [`dumpsWikidata`](wikidata/CLAUDE.md) | `dumps.wikidata` | Wikidata's items and properties |
| [`pageviews`](pageviews/CLAUDE.md) | `pageviews` | page views, also from the API |

All are published and build on `dumpsCore`, so a tool takes only what it uses; `dumps` itself only groups them.

## Where the files are

- A program chooses one `DumpSource` for a whole run: a `Site`, which may keep its downloads in a folder, or a `Folder`, such as Toolforge's. `DumpSource.fromEnv` finds it. `dumpsWikidata` takes the path of its file instead.
- All have the layout of the site. `SiteLayout` says where each file lies; a new kind of dump gets its place there.
- **A `Folder` is only read.** Nothing is asked of the network, and a file that it lacks is `NoFile`, never downloaded in its place.

## What is kept

These are the rules of `DumpStore`, `ContentStore` and `HistoryStore` (page views have a [store of their own](pageviews/CLAUDE.md)):

- A download is written to `.mediawiki4s-*.part`, checked, and only then gets its name. A `.part` file that a killed program left is safe to delete.
- Only a file that is not the one the site now describes is removed or replaced: one that the site has made again, or another put under its name by hand. It goes before the new status is kept. All else stays until its owner deletes it.
- A folder belongs to one account and one site: a mirror needs its own, since each would remove the other's files.
- Two programs of one account may share it without a lock. For tables and page texts each looks again after its own renaming, and `CheckedFile` opens the very file that was checked: do so in new code. A history file only gets its name once its length is right.
- Tables put there by hand need the run's `dumpstatus.json` beside them, page texts their `SHA256SUMS`, history files nothing.

## Tables

- `DatabaseDumps` finds a `DumpRun`, a `TableReader` as `TableFile` is; `raw` reads a table without an object. `latest` passes over a run that has yet to finish a table and fails as `NoTable` for one that does not list it, so **an older run is never given unnoticed**.
- `dumps.tables` is generated: never edit it, run `sbt generateModules`. A column's type comes from `table-columns.tsv` ([codegen](../codegen/CLAUDE.md)). An enumeration is open (`Other`); an `Option` is only where the schema allows `NULL` or a value means none.
- `PageIndex` and `CategoryGraph` hold a run in memory. The tables, the edits and the texts stream, and so does new code unless its scaladoc says what it needs.

## Rules for all

- **A `DumpError` names files, addresses, tables and columns, never a value from a dump**: no title, account or text. What may not be read stays the `IOException` that names it; a connection that never opens stays sttp's `SttpClientException`.
- **dumps.wikimedia.org allows three connections per address and may block one that takes more.** Each `pageviews.Dumps` keeps to it, `HistoryFiles` and `PageDumps` ask one thing at a time, which is the default for new code; `DatabaseDumps` caps nothing, and nothing counts them together, so the caller must.
- What `fold` is given as `zero` and `add` runs on several threads and must touch nothing shared.
- Use what is there: `Http` (retries, the User-Agent), `SiteListing`, `FolderFiles`, `PartialFile` for a download, `Bzip2`, and for one long text, packed with bzip2 or not, `TextParts` with `ReadThreads` and `WorkInOrder`. `SiteContent` and `FolderContent` of `pages` show how a site and a folder answer alike.
- Compressed data may hold the mark of a bzip2 block by accident. `TextParts` joins a block that does not unpack with the next (`Block.joined`); `WikiSlice` of `pageviews` fails as `Damaged`.
