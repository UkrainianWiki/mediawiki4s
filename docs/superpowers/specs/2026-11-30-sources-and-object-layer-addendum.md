# Sources and object layer: addendum to the API client architecture design

Three sketches that test the design in
[2026-11-30-api-client-architecture-design.md](2026-11-30-api-client-architecture-design.md)
against sources other than the Action API and against what three real consumers do: a field
mapping for the shared records, a matrix of what each source can serve, and usage examples written
as the code a caller would write. They are sketches, not plans. Where they changed the design or a
plan, the last section says so and the change has been made in the same commit.

How the facts were obtained, all on 2026-11-30: format details were read from the export schema,
MediaWiki's schema file and manual pages, the wiki replicas help page, the Wikibase JSON
specification, dump directory listings and the first bytes of real dump files, and from live API
responses of public wikis. The consumer scenarios were read from the default branches of legacy
scalawiki (last commit 2026-10-28), of the jury tool that uses it (last commit 2026-11-21), and of
Montage, the Python jury tool that runs on Toolforge (commit `b61e1da` of 2026-11-30).
"Not verified" at the end lists what rests on less than that.

## 1. What three consumers do

**The contest bots (legacy scalawiki, `scalawiki-wlx` and `scalawiki-bots`).**

- A statistics run reads monument lists from the pages of a language wiki that embed a list
  template (about 115,000 rows), parsed from wikitext with the Sweble wrapper; reads contest images
  from Commons by category and by template transclusion, with info, the current revision's text
  and image info; matches images to monuments by an id inside a template of the file description;
  resolves authors through a chain (description template, credit template, original uploader from
  the upload history, a rename map, the current account); and publishes many report pages and
  charts to two wikis through a write gate, with a failure summary and a dry-run mode.
- Monument lists are updated in place: template parameters are rewritten in the parsed tree and
  each page is saved with revision-based conflict detection and up to three retries, serially.
- Freshness is decided by a cheap sweep of page ids and revision ids over a generator, against CSV
  caches of images, monuments and deleted files.
- User flows: bulk lookups, contributions in a time range, accounts on other wikis, messages and
  mass-message lists. Other bots walk category trees with language links and read full revision
  histories.
- No Wikidata, no database, and the dumps module has no consumer. The project's README still names
  several back ends (API, XML dumps, database) as a goal.

**The jury tool (a web application with its own database and views).**

- Imports contest files from a category, a template, a page or a pasted title list as resumable
  background jobs: one API response per step, the `continue` map saved as the job's cursor, image
  info and the current revision's text in the same request, 500 or 50 per request by the session's
  rights.
- Detects deleted and renamed files by asking for page ids again, triggered when a thumbnail stops
  loading. It does not store revision ids or hashes, and its notes wish it could.
- Shows thumbnails at fixed heights with 1.5x and 2x variants, building the thumbnail address from
  the original address by hand and restricted to the widths the image servers accept.
- Checks that a juror's wiki account exists and can receive mail. Signs users in with Wikimedia
  OAuth 2. Writes nothing to any wiki.
- Keeps four hand-converted representations of an image (library page, its own class, database
  row, view model), and uses the library's monument class directly as a database type.
- Its notes on the current library: results silently drop pages that fail to parse (a deleted
  file's `missing` answer), every query follows `continue` to the end so a one-response wrapper
  had to be written, the user agent is generic, and chart and statistics dependencies come along
  with the client.

**Montage (a jury tool in Python that reads the database replicas).** It is the only one of the
three that uses a database, and it shows what the later `db` module is for.

- The files of a category come from one query on the Commons replica: `categorylinks` joined to
  `linktarget` and `page`. Since September 2026 the link tables are on a separate replica host, so
  Montage opens a second connection there and combines the results itself.
- File details come from a second query, 500 names or file ids at a time: `file` joined to
  `filerevision`, `actor` and `filetypes`, with a subquery for the earliest revision that is not
  deleted. One query gives the first uploader and upload date, the latest version's size and MIME
  type, and whether the file was uploaded again.
- A bare number in an import list is classified as a page id or a revision id by two small queries.
- A connection is opened per lookup and closed afterwards; credentials come from the Toolforge
  configuration file; hosts can be overridden.
- In local development the replicas are out of reach, so the same lookups fall back to the tool's
  own public web endpoints. Lookups by file id have no fallback.
- The Action API is used where it suits: image info and thumbnails for display, user search,
  category autocomplete, and one call that turns a user name into a global account id.
  Thumbnails are addressed through `Special:Redirect/file/{name}` with a width, with no address
  arithmetic.
- Its rules need the first uploader and upload date (contest window, conflict of interest with
  jurors), dimensions and MIME type. Nothing is refreshed after import.
- It stores the uploader's local account id beside its own users' global ids and compares names
  only: the two kinds of id do not meet.

What all three ask of a high-level API: a stream of the files of a category or of the pages embedding a
template, with chosen properties and the text of the same revision; a one-response step with a
cursor that can be stored; a cheap "what changed" sweep; a report of missing, deleted and moved
pages instead of silence; thumbnails from the server; template parameters read and rewritten
without losing the rest of the text; guarded saves; user lookups; several wikis side by side.

## 2. Record field mapping

Where each field of the shared records comes from. "DB" is the MediaWiki 1.47 schema, which is
also what the wiki replicas expose (as views) and what the SQL dumps contain for the tables that
are published.

| Field | Action API (`formatversion=2`) | XML dump (export 0.11) | Database; published as SQL dump? |
|---|---|---|---|
| page id | `pageid` | `<page><id>` | `page.page_id`; yes |
| namespace | `ns` | `<page><ns>` | `page.page_namespace`; yes |
| title | `title`: prefixed, spaces | `<title>`: prefixed with the local namespace name, spaces | `page_title`: no prefix, underscores; yes |
| redirect | `redirect: true`, absent otherwise | `<redirect title="…"/>` gives the target too | `page_is_redirect`; target in `redirect`; yes |
| latest revision | `lastrevid` (`prop=info`) | not a field; the one revision of a current-only dump | `page_latest`; yes |
| length | `length` | not a field; `bytes` of the latest text | `page_len`; yes |
| content model | `contentmodel` | `<model>` of the revision | `page_content_model`, nullable; yes |
| touched | `touched` | not available | `page_touched`, `YYYYMMDDHHMMSS`; yes |
| revision id, parent | `revid`, `parentid` | `<id>`, `<parentid>` (omitted when none) | `rev_id`, `rev_parent_id`; **no dump** |
| timestamp | ISO 8601 | ISO 8601 | `rev_timestamp`, `YYYYMMDDHHMMSS`; no dump |
| contributor | `user`, `userid`; `anon: true` for an IP; `temp: true` for a temporary account; `userhidden: true` with both absent | `<username>` and `<id>`, or `<ip>`; `<id>0</id>` with a name that is not an IP occurs; `deleted="deleted"` when hidden | `rev_actor` to `actor` (`actor_user` null for an IP); `user.user_is_temp`; hidden by `rev_deleted & 4`, and replicas then return a null actor; `actor` and `user` have no dump |
| comment | `comment`; `commenthidden: true` | `<comment>`, omitted when empty; `deleted="deleted"` | `rev_comment_id` to `comment`; hidden by `rev_deleted & 2`; no dump |
| minor | `minor`, always a boolean | `<minor/>` present or absent | `rev_minor_edit`; no dump |
| size in bytes | `size` | `bytes` attribute of `<text>`, per slot, also in stubs | `rev_len`, nullable; `content.content_size` per slot |
| SHA-1 | `sha1`: **hexadecimal**, 40 characters; `sha1hidden: true` | `<sha1>`: **base 36**, 31 characters; empty when the text is hidden | `rev_sha1` **was removed in 1.46**; only `content.content_sha1` per slot, base 36 |
| text | `slots.main.content`; `texthidden: true` | `<text>` in content dumps, empty in stubs | through `slots` and `content` to `text`, which is not available on replicas or as a dump |
| file version | `imageinfo`: `timestamp`, `user`, `userid`, `comment`, `size`, `width`, `height`, `sha1` (hex), `mime`, `url`, `archivename` (old versions only); `filehidden: true` drops `url`, `sha1`, `mime` | `<upload>` exists in the schema without dimensions or MIME type; none was seen in a Wikimedia dump | `image` (current) and `oldimage`, or the newer `file` and `filerevision`; keyed by **file name**, not page id; MIME type in two columns; SHA-1 in base 36; the address is stored nowhere; only `image` is published, with uploader and description as ids into unpublished tables |

### What the mapping changes

1. **One hash, two encodings.** The same revision yields a 40-character hexadecimal string from the
   API and a 31-character base 36 string from a dump or the database. The record holds a `Sha1`
   value with one canonical form and a constructor per encoding. From a database the revision-wide
   hash no longer exists, so a record built there carries the main slot's hash when the revision
   has one slot and nothing otherwise.
2. **Two kinds of contributor are not enough.** Temporary accounts are in use on the large
   Wikimedia wikis and carry most unregistered editing. They have an account id, so "id present
   means registered" files them wrongly. XML also writes account id 0 with a name that is not an
   IP address, for imported and very old edits. `Contributor` gets five cases: named, temporary,
   IP, unregistered name, hidden. An XML dump has no flag for a temporary account; its reader can
   only recognise one by the site's name pattern, and yields `Named` without it.
3. **Hidden is not the same as absent.** A comment can be missing because it is empty, because it
   was not asked for, or because an administrator hid it; the last matters to anyone displaying or
   comparing revisions. Records carry a `Visibility` beside the optional fields.
4. **Titles.** Each source can give a namespace number and the text after the prefix without a
   namespace table: the API and XML by cutting the prefix when the namespace is not 0, the database
   by turning underscores into spaces. Records therefore hold a `Title(ns, text)`, and rendering
   the prefixed form is the codec's job. The XML header has local namespace names only; aliases
   and canonical names are in a separate small file of each dump run.
5. **Pages.** `touched`, `length`, the latest revision and the content model are optional for good
   reason: an XML dump has none of them as page fields. The redirect target is worth keeping, as
   XML and the `redirect` table both give it.
6. **File versions need the file's name**, because outside the API nothing keys a file by page id.
   The address exists only in the API. From SQL dumps a file version has no uploader name, no
   description and no history.

The revised records (they replace the first version in the design's "Shared model"):

```scala
package ua.org.wikimedia.mediawiki4s.record

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}   // opaque ids (opaque-ids design)

/** A SHA-1 held as 40 lower-case hexadecimal characters, whatever the source's encoding. */
opaque type Sha1 = String
object Sha1:
  def fromHex(value: String): Option[Sha1]        // the Action API
  def fromBase36(value: String): Option[Sha1]     // XML dumps and the database
  extension (sha1: Sha1)
    def hex: String
    def base36: String                            // 31 characters, zero-padded

enum Contributor:
  case Named(id: UserId, name: String)
  case Temporary(id: UserId, name: String)         // registered, not named
  case Ip(address: String)
  case Unregistered(name: String)                 // no account id and not an IP address
  case Hidden

/** Which parts an administrator has hidden; distinguishes "hidden" from "empty" and "not asked". */
final case class Visibility(contentHidden: Boolean = false, commentHidden: Boolean = false,
    contributorHidden: Boolean = false)

final case class PageRecord(pageId: PageId, title: Title, redirect: Option[Boolean] = None,
    redirectTarget: Option[Title] = None, latestRevId: Option[RevisionId] = None,
    length: Option[Long] = None, contentModel: Option[String] = None, touched: Option[Instant] = None)

final case class RevisionRecord(revId: RevisionId, pageId: Option[PageId], parentId: Option[RevisionId],
    timestamp: Instant, contributor: Option[Contributor], comment: Option[String],
    minor: Option[Boolean], bytes: Option[Long], sha1: Option[Sha1], content: Option[String],
    contentModel: Option[String], visibility: Visibility = Visibility())

final case class FileVersionRecord(file: Title, timestamp: Option[Instant],
    contributor: Option[Contributor], comment: Option[String], bytes: Option[Long],
    width: Option[Int], height: Option[Int], sha1: Option[Sha1], mime: Option[String],
    url: Option[String], archiveName: Option[String], visibility: Visibility = Visibility())
```

## 3. What each source can serve

"Scan" means the answer exists only by reading the whole file. A SQL dump is a text file: the
indexes of its table exist only after it is loaded into a database, at which point it behaves like
the database column.

| Relation or lookup | Action API | Database (replicas, own) | SQL dump file | XML dump | Search-index dump | Wikibase JSON dump |
|---|---|---|---|---|---|---|
| page by id or title | yes | yes | scan (`page`) | scan; by title through the multistream index | scan | no |
| page text | yes | no on replicas (`text` is withheld) | no | yes (content dumps) | yes (`source_text`) | no |
| pages in a category | `categorymembers` | `categorylinks` through `linktarget` | scan | no | scan (`category` per page) | no |
| categories of a page | `prop=categories` | yes | scan | no | yes, per page | no |
| links from a page | `prop=links` | `pagelinks` through `linktarget` | scan | no | yes (`outgoing_link`) | no |
| what links to a page | `backlinks`, `linkshere` | yes | scan | no | scan | no |
| templates used on a page | `prop=templates` | `templatelinks` through `linktarget` | scan | no | yes (`template`) | no |
| pages embedding a template | `embeddedin`, `transcludedin` | yes | scan | no | scan | no |
| files used on a page | `prop=images` | `imagelinks` through `linktarget` | scan | no | not established | no |
| pages using a file | `imageusage`, `fileusage` | yes | scan | no | no | no |
| a file's use on other wikis | `globalusage` (extension) | a Commons table, not examined | not established | no | no | no |
| language links | `prop=langlinks` | `langlinks` | scan | no | no | through site links |
| redirects to a page | `prop=redirects` | `redirect` | scan | scan (each page names its target) | yes (`redirect`) | no |
| revisions of a page | `prop=revisions` | yes | **no** (not published) | history dumps, in file order | no | no |
| contributions of a user | `usercontribs` | yes, through a dedicated view | no | scan | no | no |
| versions of a file | `prop=imageinfo` | yes | current version only, no uploader name | no | no | no |
| a file's first upload (who, when) | every version of each file must be read | one query for 500 files | no | no | no | no |
| a file by its file id | no | yes | no | no | no | no |
| a page's Wikidata item | `pageprops` (`wikibase_item`) | `page_props` | scan (`page_props`) | no | yes (`wikibase_item`) | scan of site links |
| an item's statements and site links | `wbgetentities` | no | no | no | no | yes, one entity per line |

What this decides for the object layer (project 6):

- **A handle belongs to a source, not to a `Wiki`.** The API is the first source and the only one
  that serves everything; a database serves most relations and no text; a dump serves a scan.
  Binding handles to `Wiki` would make the object layer, and any interface built on it, useless
  for the other sources.
- **A source says what it supports.** Relations are values (already in the design); a source
  lists the relations it can follow, and following one it cannot fails with a typed error naming
  both. An interface shows only what the current source offers. Capabilities checked by the
  compiler were considered and set aside: the interface has to ask at run time anyway, and a
  loaded SQL dump gains capabilities a raw one lacks.
- **One result type over all sources.** A minimal `Results[F, A]` in the shared model (pull the
  next chunk, fold, take, map); `Pager` extends it, a dump reader and a database query implement
  it, and the stream adapters are defined on it. This is an addition to project 1's `Pager`, made
  when the first other source is built.
- **A cursor that can be stored.** The jury tool saves the continuation between job steps. Every
  pager's continuation, including the position in a batched title list, has to survive being
  written down and handed to a fresh pager. Project 2 now pins this with a test.
- **Identity across sources.** A page is a site plus an id or a `Title`; the site id is the one
  `siteinfo` reports and Wikidata site links use, so a page and its item meet on it. A set of
  sources addressed by site id replaces building host names by hand, which both consumers do today.

```scala
// Sketch, not compiled. Names are placeholders.
opaque type SiteId = String                         // "ukwiki", "commonswiki"
enum PageKey { case ById(id: Long); case ByTitle(title: Title) }

trait Results[F[_], A]:
  def pull: F[Option[(Vector[A], Results[F, A])]]   // the one primitive; adapters unfold over it
  def take(n: Int): F[Vector[A]]
  def foldLeft[B](zero: B)(f: (B, A) => B): F[B]
  def map[B](f: A => B): Results[F, B]

final case class Relation[From, To](name: String, from: Kind[From], to: Kind[To])

trait Source[F[_]]:
  def site: SiteId
  def titles: F[TitleCodec]
  def relations: Set[Relation[?, ?]]
  def follow[A, B](relation: Relation[A, B], from: A): Results[F, B]   // fails with Unsupported
  def pages(keys: Seq[PageKey]): Results[F, PageStatus]                // found, missing, moved, invalid
```

What Montage adds to these decisions:

- **It already does "one relation, another source".** Its category and file lookups run on the
  replicas in production and through web endpoints in development. A source abstraction with the
  API as one implementation and the database as another is the same idea with types.
- **The first upload of a file is a need of all three consumers** (the bots' author chain, the
  jury tool's author resolution, Montage's contest rules) and the clearest case for the database:
  the API has to read every version of every file. The object layer gets a relation for it, and
  the `db` module a ready query, returning the first and the latest version and the version count.
- **Composition across replica hosts belongs inside the `db` module.** A caller asks for the
  files of a category with their details; that the links and the file tables cannot be joined on
  the server is the module's business.
- **A file has three identities**: its name, its page id and, in the new schema, a file id that
  the API does not expose. A contributor's account id is local to one wiki, and the global account
  id is a different number from a different source. Records keep the local id; a global id needs
  its own lookup; the design's `AccountRecord` keeps the two apart.
- **Working practice for replicas**: a connection per lookup, value lists of 500, credentials
  from the platform's configuration file, hosts overridable, a stream in bounded chunks.

Constraints the later modules inherit, found while filling the matrix:

- **Link tables are normalised.** `templatelinks`, `pagelinks`, `categorylinks` and `imagelinks`
  no longer hold titles; every link relation goes through `linktarget` (complete in core by 1.46
  and on the production wiki sampled). `categorylinks` sort keys are binary and not valid UTF-8,
  so a dump reader must work on bytes.
- **File tables are mid-migration.** `file` and `filerevision` exist beside `image` and
  `oldimage`, and which pair is read differs by wiki. A database module has to handle both or wait.
- **Replicas** allow no joins across databases, no connection pools and no idle connections, are
  not reachable from the internet, and withhold `text`. Commons link tables sit on a separate
  host, so some joins must be done by the client.
- **The schema is machine-readable**: `sql/tables.json` in MediaWiki core since 1.44 (earlier under
  `maintenance/`), an array of tables with columns, types, indexes and primary key, described by a
  JSON schema. Generating row types from it is feasible.
- **XML dumps are changing.** The full-history, current-with-all-pages and stub files stop after
  January 2027. `pages-articles` (with the multistream index) stays; history moves to new content
  exports in the same XML schema, split across files per page range. A reader should target those.
- **Published SQL dumps** now put one row per line. They cover pages and every link table, and
  nothing that names a person: no revisions, users, actors or comments.
- **Wikidata.** The API and the dump use the same top-level keys today. A decoder must tolerate
  unknown keys (the format's stability policy allows additions), absent parts when a request
  filtered them, labels under the language code `mul`, time values that are not instants (year
  precision, year zero) and decimal strings. Commons media info uses `statements` where items use
  `claims`. Wikibase modules ignore `formatversion=2` for booleans.
- **Search-index dumps** moved to a new directory and are weekly; one document per page gives the
  page record, the wikitext and several outgoing relations in a single pass, which makes them the
  cheapest offline source for "pages with their categories and templates".

## 4. What the caller would write

Sketches, not compiled; names are placeholders; accounts and titles are made up. They assume the
object layer of project 6 on the layers of projects 1 to 5.

**A. Import the files of a contest category as a resumable job (jury tool).**

```scala
val commons = Wiki("commons.wikimedia.org")
val files = commons.category("Category:Images from Example contest 2026").files.load(
  _.prop(Info())
    .prop(Revisions(Revisions.recordFieldsWithContent))
    .prop(ImageInfo(ImageInfo.recordFields ++ ImageInfo.thumb, ImageInfoParams().urlwidth(320)))
)
// one job step: one request, then store the cursor with the rows
val step = files.step(job.cursor.map(Continuation(_)))
step.map(b => job.save(rows = b.items.map(toRow), cursor = b.next.map(_.params)))
```

The step, the cursor and the three properties in one request exist in projects 1 and 2. New here:
the thumbnail address from the server (added to project 2) and `category.files` (project 6).

**B. Which of these stored files were deleted or moved (jury tool, bots' deleted-files cache).**

```scala
commons.source.pages(storedIds.map(PageKey.ById(_))).foldLeft(Changes.empty) {
  case (acc, PageStatus.Missing(key))        => acc.deleted(key)
  case (acc, PageStatus.Found(page)) if page.title != known(page.pageId) => acc.moved(page)
  case (acc, _)                              => acc
}
```

Built on `PageResult`, which already reports missing and invalid pages instead of dropping them.

**C. The cheap sweep that keeps a cache fresh (bots).**

```scala
commons.category("Category:Images from Example contest 2026").files
  .load(_.prop(Revisions(Revisions.ids)))
  .map(f => (f.pageId, f.props.revisions.head.revid))        // compare with the cached pairs
```

This is `wiki.pages.revisionIds(generator)` of project 2 under another name.

**D. Monument lists from the pages that embed a template, parsed (bots).**

```scala
val uk = Wiki("uk.wikipedia.org")
val rows = uk.template("Template:Example list row").transclusions
  .load(_.prop(Revisions(Revisions.recordFieldsWithContent)))
  .map(page => Wikitext.parse(page.text).templates("Example list row").map(Monument.fromTemplate))
```

Needs the markup module ([a parser of our own](2026-12-26-wikitext-parser-design.md) since 2026-12-26). `Monument` stays in the application.

**E. Rewrite a template parameter on many pages, serially, with conflict retry (bots).**

```scala
titles.foldLeftF(Summary.empty) { (summary, title) =>
  uk.page(title).edit(summary = "add images") { text =>
    Wikitext.edit(text)(_.templates("Example list row").foreach(row => row.set("image", best(row("id")))))
  }.map(summary.add)
}
```

`pages.edit` with conflict retry, pacing, dry run and a result per page are project 3. The bots
publish through a gate with four writes in flight; the design's default is one request at a time
and ten seconds between writes, so a statistics run that publishes hundreds of pages needs the
configured values, and the default deserves a second look (open question 1).

**F. One relation, another source.**

```scala
def filesOf[F[_]](source: Source[F], category: Title) = source.follow(Relations.categoryFiles, category)

filesOf(commons.source, cat)                      // Action API
filesOf(Db.replica("commonswiki"), cat)           // database module, later
xmlDump.relations.contains(Relations.categoryFiles)   // false: an interface would not offer it
```

**G. Users across wikis (bots, jury tool).**

```scala
commons.users(names).load                          // found, missing, invalid; emailable
sites("ukwiki").user("ExampleUser").contributions.before(deadline).take(1)
commons.user("ExampleUser").talk.addSection("Thanks", text, summary = "contest results")
```

**H. From a page to its Wikidata item (neither consumer does this today; lists carry item ids).**

```scala
val item = uk.page("Example monument").item                    // through page properties
wikidata.items(rows.flatMap(_.wikidataId)).load.map(e => e.id -> e.statements(P("P625")))
```

**I. The first uploader of each file of a category, from the database (Montage).**

```scala
val replica = Db.replica("commonswiki")                        // database module, later
replica.follow(Relations.categoryFiles, cat)                   // links host, combined by the module
  .loadFiles                                                   // 500 per query
  .map(f => (f.file, f.first.contributor, f.first.timestamp, f.latest.mime, f.versions))
```

The same lines run against `commons.source`, at the price of one request per file for the history.

**J. What an interface asks.**

```scala
source.relations.filter(_.from == Kind.Category)   // what can be followed from a category here
fields.labels                                      // the columns of a selected row
```

What stays with the applications: the monument and contest model, author resolution (the library
supplies its parts: template parameters, the first uploader of a file, a user page's links), the
caches and their freshness rules, jobs, and the mapping to their own database.

## 5. What this changed

Made in the same commit:

- **Design, shared model:** the records above replace the first version; `Title` in records;
  `Sha1`, five kinds of contributor, `Visibility`.
- **Design, object layer:** handles belong to a source; a source lists its relations; one result
  type; storable cursors; site ids (decisions 20 and 21).
- **Design, later modules:** the facts of section 3; the markup section no longer counts on HTML
  dumps, whose free mirror ended in March 2025.
- **Project 2 plan:** the records task follows the revised records and adds the flags they need to
  the revision and image bindings; a small task pins that a stored continuation resumes in a fresh
  pager; a small task adds thumbnail addresses from the server.

Not changed, and why:

- **Projects 0, 1, 3 and 4** are specific to the API and are untouched.
- **`Results` under `Pager`** is an addition that can wait for the first other source.
- **One real second source before publication.** A small XML reader that yields these records,
  placed after project 2 and before project 5, is still the recommended check; legacy scalawiki's
  dumps module (a streaming reader with an offset index and bzip2 handling) is the thing to port.
  It has no plan yet.

## 6. Open questions and what is not verified

1. **Write pacing defaults.** One request at a time and ten seconds between writes is the cautious
   convention; the bots run four writes in flight. The owner decides the default.
2. **Minimum MediaWiki.** 1.47 became the long-term-support release on the day of this research;
   1.43 is still supported. The floor (decision 7) and the container image version are unchanged
   here.
3. **Temporary accounts in XML.** Recognising them needs the site's name pattern; whether a dump
   run publishes it was not established.
4. **The revision-wide hash from a database** for revisions with several slots: the rule above
   returns nothing; whether to compute it was not decided.
5. **Files and accounts as records of their own.** Settled after this addendum was first written:
   the shared model now has `FileSummary` (name, page id, file id, first and latest version,
   version count) and `AccountRecord` with separate local and global ids (decision 22 of the
   design). Still open there: whether `list=users` can return the global id, and whether the
   replicas expose the CentralAuth tables.
6. **Which file tables to read.** Montage reads `file` and `filerevision` on the Commons replica
   and treats the migration as done; the schema research found the old tables still being the
   ones read on Commons. One of the two is out of date; this has to be settled against the
   replica before the `db` module is designed.

Not verified: that a current Wikimedia dump carries `<upload>` elements (none was seen); the
meaning of a null `page_content_model`; revision order inside a `<page>`; the columns of the
Commons table behind cross-wiki file usage; the field list of search-index documents beyond one
sample; the `suppressed` flag of revisions (read in source, not seen live); that current Enterprise
HTML snapshots carry Parsoid annotations (only an archived 2025 sample was read); the jury tool's
note that the image servers accept only fixed thumbnail widths.

## Sources

- Export schema: https://www.mediawiki.org/xml/export-0.11.xsd
- Schema file: https://github.com/wikimedia/mediawiki/blob/master/sql/tables.json and
  https://www.mediawiki.org/wiki/Manual:Database_layout
- Wiki replicas: https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas
- Content exports replacing the legacy XML dumps:
  https://wikitech.wikimedia.org/wiki/MediaWiki_Content_File_Exports
- Wikibase JSON: https://doc.wikimedia.org/Wikibase/master/php/docs_topics_json.html and
  https://www.wikidata.org/wiki/Wikidata:Stable_Interface_Policy
- Temporary accounts: https://www.mediawiki.org/wiki/Help:Temporary_accounts
- Search-index dumps: https://dumps.wikimedia.org/other/cirrus_search_index/
- HTML dumps: https://dumps.wikimedia.org/other/enterprise_html/ and
  https://enterprise.wikimedia.com/docs/snapshot/
- Live API responses of test.wikipedia.org, commons.wikimedia.org, en.wikipedia.org and
  www.wikidata.org, and dump files of one wiki's run of 2026-11-01.
