# Opaque ids and namespaces

## Intent

A page id, a revision id, a user id, a log id and a namespace are all plain numbers in the library
today (`Long`, `Int`), next to other plain numbers: sizes, counts of views, offsets, limits. Nothing
stops one from being passed where another belongs, and a signature such as
`Map[Long, Vector[Long]]` does not say what it maps. The popular bot's `pageviews.PageId` (pull
request #58) showed the cure: an opaque type over the number, which the compiler tells apart from
every other number and the program still holds as a `long`. This design carries that through the
shared model, `core`, the packs and the bots, and then through the generated request classes.

Where it matters most is the oversight bot: it suppresses revisions and blocks users by id, and it
holds a user's local and CentralAuth ids side by side. A swapped id there acts on the wrong item.

## Decided by the owner

- **Revision deletion is typed at both ends** (below): entry points per kind in `core`, and a
  kind-indexed key in the oversight bot.
- **Step 2's two pull requests are an exception** to the rule that splits generated and
  hand-written code (below).
- **Typed literals only.** A caller writes `PageId(123)` and `Namespace.File`; no entry point keeps
  a `Long` or `Int` overload beside the typed one. Nothing is released yet, so no caller breaks.
- **Namespaces are in**, as well as the ids.
- **One pull request per type**, end to end (model, `core`, packs, bots, documents), **`PageId`
  first**.
- **The generator follows as a second step**: the request classes' setters take the types too.

## Goals

- `PageId`, `RevisionId`, `UserId`, `GlobalUserId` and `LogId` over `Long`, and `Namespace` over
  `Int`, each defined once, in `model`, and used by every project.
- Every hand-written public signature that carries one of them (rows, records, results, entry
  points, ports of the bots) names the type, not the number.
- After the second step, the generated setters of those parameters take the types too, and the
  documents' snippets write them so.
- No cost at run time beyond what the plain number costs now.

## Non-goals

- Other ids: recent-change (`rcid`), block, AbuseFilter filter, file-archive and Wikibase entity ids
  (the last are strings) stay as they are; each is a candidate for the same treatment later. Since
  done for all but Wikibase's (`2026-12-24-remaining-ids-design.md`: `RecentChangeId`, `BlockId`,
  `AbuseLogId`, `AbuseFilterId`, `FileArchiveId`).
- Numbers that are not names of things (sizes, views, limits, offsets, timestamps).
- `strictEquality`: not adopted (decided on the `RevisionId` pull request; below).
- Any change on the wire: an id is sent and read as the number it is.

## Anti-goals

- An implicit conversion from `Long` or `Int`, which would let the plain number through and undo
  the check.
- Arithmetic on ids (`+`, `<` beyond the ordering), which would invite the confusion the types
  remove.
- Boxing that the plain number does not already pay: a bare id is a primitive, and an `Option`,
  a `Map` key or a collection element boxes exactly as a `Long` does. Arrays that store ids for
  speed (`PageTable`'s) stay `Array[Long]` inside, typed at their methods.

## The types (calls of the author, for the owner to check)

- **Where:** the `model` project, so that `core`, `pageviews`, the packs and the bots share one
  definition. The ids in a new package `ua.org.wikimedia.mediawiki4s.id` (`id.PageId`, …);
  `Namespace` stays in `title`. `pageviews.PageId` moves to `id.PageId` in the first pull request
  (`pageviews` is published, but nothing is released yet).
- **Shape of each** (as `pageviews.PageId` is today): `opaque type PageId = Long`; a companion with
  `apply(n)`, an extension `value` and a `given Ordering`; its `upickle.default.ReadWriter`, which
  reads and writes the number, is a `given` of `core`'s `json.IdCodecs` (amended by the JSON-free
  model, docs/superpowers/specs/2026-12-23-json-free-model-design.md: `model` depends on no JSON
  library), so readers of rows and records derive after `import …json.IdCodecs.given`.
- **`GlobalUserId` beside `UserId`:** `record.AccountRecord` holds a local id and a CentralAuth id
  side by side, and the oversight bot uses both; the two must not be interchangeable.
- **The namespace's name:** for `Namespace.File` to be a typed literal, the opaque type takes the
  name `title.Namespace`, and today's case class of that name (a wiki's description of one
  namespace: its local and canonical names, case rule, subpages, content) becomes
  `title.NamespaceInfo`, its `id` a `Namespace`. The core constants (`Media` to `CategoryTalk`)
  and `CanonicalNames` (`Map[Namespace, String]`) move to the opaque type's companion. A wiki's own
  namespace is `Namespace(100)`.
- **Equality refuses only a bare comparison.** A probe on Scala 3.9 showed that `PageId(1) == 1L`
  and `PageId(1) == RevisionId(1)` fail to compile, because `Long` has a `CanEqual` of its own. A
  wrapped one compiles and compares the numbers: `Option(PageId(1)) == Option(1L)` and
  `Vector(PageId(1)).contains(1L)` (a second probe, on the `PageId` pull request). Once a second id
  kind exists, `Option(pageId) == Option(revId)` compiles too. **Decided by the owner on the
  `RevisionId` pull request (2026-12-23): a `CanEqual` given in each id's companion, no
  `strictEquality`.** A probe there corrected the first one: two opaque ids over `Long` without a
  given compare with each other (`PageId(1) == RevisionId(1)` compiled; the first probe had a
  single id kind); with the givens a bare comparison of two kinds, or of an id with a number, is
  refused in any code. Wrapped comparisons (`Option(pageId) == Option(revId)`, collections) still
  compile and compare the numbers: `strictEquality` would refuse them, but a probe on the bots found
  121 places from about 30 types (their own enums, `PageId`, a pack's enum, JDK types, a generated
  enum) that would each need a `CanEqual`, a ceremony the owner did not take. What was probed, and
  Scala's work that may make strict equality cheaper (SIP-67 and its follow-ups), are in
  [docs/code-style-tooling.md](../../code-style-tooling.md#strict-equality-scalas-work-to-watch),
  where they are tracked. ScalaTest's `shouldBe` compares as `Any`,
  so a test must write its expected values typed (`Vector(PageId(3))`, not `Vector(3L)`): the
  latter passes whatever the type, as `PageTableSpec` showed in #58.

## Approaches

- **By type (chosen by the owner):** one pull request per type, end to end. Each is reviewable on
  its own and leaves the build whole; a type's every use is changed at once, so no signature
  holds a typed id beside a plain one of the same kind.
- **By layer:** model, then `core`, then packs, then bots, every type at once. Fewer pull requests,
  but each is huge, and between them a layer holds typed and plain forms of the same id.
- **All at once:** one pull request. The fewest steps, and a diff no one can review.

## Step 1: the hand-written code, one pull request per type

In this order, each pull request complete and green on its own:

1. **`PageId`**, with this design.
2. **`RevisionId`**.
3. **`UserId` and `GlobalUserId`** (together: they meet in `AccountRecord` and the CentralAuth
   bindings).
4. **`LogId`**.
5. **`Namespace`** (the rename to `NamespaceInfo`, `Title`, `TitleCodec`, `SiteInfo`).

Each one types, for its kind:

- the shared model: the records (`PageRecord.pageId`, `RevisionRecord.revId` and `pageId`,
  `FileSummary`, `AccountRecord`), `title`;
- `core`: the query engine's page sets and results (`wiki.query.pageIds(Seq[PageId])`,
  `revIds(Seq[RevisionId])`, `PageResult.Found.pageId`, `Missing.pageId`), the rows of every
  binding's selection and of the models in `model/`, the writes' results, `wiki.pages`
  (`revisionIds` and the rest), and the conveniences keyed by an id;
- the packs' rows (`GlobalUsage`, `WbGetEntities`' `info`, `GlobalUserInfo`, `AbuseLog`'s user and
  revision ids);
- the bots (the oversight bot's ports, plans and reports; the popular bot, already on `PageId`,
  follows the move);
- `pageviews` (the move);
- the documents: README and the migration guide's code (compiled by `examples`), the
  architecture design's "Cross-project contract" where a signature there changes (in the same
  commit, as CLAUDE.md asks), `docs/compatibility.md` (a line on what the types promise: their
  wire form is the number), CLAUDE.md.

**Revision deletion: the kind and the id type travel together.** `revisiondelete` takes one list of
ids whose meaning depends on its `type` (`RevisionDeleteParams(type, ids: Seq[String])`): revision
ids for `revision` and `archive`, log ids for `logging`, and the answer names an `archive` or
`oldimage` item by its `yyyyMMddHHmmss` timestamp, a `filearchive` item by its own id. Today
`model.RevDelItem.id` reads every one of them as a `Long`, and the oversight bot keys its items by a
pair of a kind and a `Long` (`ItemType`, `ItemRef`, `ItemKey`, `Suppression` in its `Model.scala`),
kept apart only by guards such as `s.itemType == ItemType.Revision && carryingIds(id)`
(`Applier.scala`) and a timestamp turned back into a number (`WikiSiteWriter.scala`). A name file
cannot type this request (step 2), so the typing is hand-written, at both ends (decided by the
owner, after a separate look at the alternatives):

- **`core`: one entry point per kind**, each taking its own arguments as `Protect(title,
  protections, expiry, reason)` does, and a result whose items carry that kind's id:
  `RevisionDelete.revisions(target, ids: Seq[RevisionId], …)`,
  `archived(target, at: Seq[Instant], …)` and `logEntries(ids: Seq[LogId], …)`, giving
  `RevisionDeleteResult[Id]` with `RevDelItem[Id]` (`Instant` for the timestamped kinds; `core`
  owns the `yyyyMMddHHmmss` form). `apply(params)` stays, giving `RevisionDeleteResult[Long]`: the
  one named exception, since its kind is known only when it runs. `oldimage` and `filearchive`
  entry points are not needed by the bot (it hands old file versions off) and may come later.
- **The bot: a key whose id type follows its kind.** A `Kind[Id]` (`Revision` and `Archive` over
  `RevisionId`, `Logging` over `LogId`) indexes `ItemKey[Id]`, `ItemRef[Id]` and `Suppression[Id]`,
  so one suppression cannot mix kinds and a log id cannot be compared with a revision id; a match
  on the kind refines the id type in each branch. The engine's kind-generic code (`suppressAll`,
  the verifier) stays one code path, with one checked narrowing, kept in `Kind`, where it groups
  across kinds. The optional `pageId` and `target` of a ref stay as they are; a sum type with exact
  fields per kind (`Suppression.Revisions | Archived | LogEntries`) would remove those guards too,
  at the cost of three copies of the shared code, and may follow later.
- **Rollout:** the `RevisionId` pull request brings `revisions`, `archived`, the generic result and
  the bot's `Kind`, with `Kind.Logging` over `Long` for the time being; the `LogId` pull request
  adds `logEntries` and turns `Kind.Logging` to `LogId`.

**Reading an id for which the server sends 0 for none.** `Fields.optionalId` is a
`Define[Long, Option[Long]]` today. It becomes generic over the id's type, so that a revision's
`parentid` reads as `Option[RevisionId]` and an anonymous edit's `userid` as `Option[UserId]`,
still `None` for 0, absent or `null`. How it learns to see 0 in a type it cannot open (an evidence
given by each id's companion, or the id's reader) is the builder's.

**Where the generated classes still take numbers.** Until step 2 a binding that fills a generated
setter unwraps the id there (`params.pageids(ids.map(_.value)*)`): inside the library, at the one
call, never in a caller's code. A caller who builds the generated params by hand writes `.value`
until step 2; the `Namespace` pull request is the one where that is common
(`CategoryMembersParams().namespace(…)`), so step 2's namespaces come right after it.

**The typed snippets.** Where `Snippet.typed` writes a call that takes an id or a namespace (a
`pageIds` page set, a convenience keyed by an id), it writes the typed literal; the regenerated
`CoreTypedExamples.scala` goes in the same pull request, as CI's `generated` job requires.

**Proof in each pull request:** a compile test (`typeCheckErrors`) that the plain number is refused
at the entry points the pull request types (`wiki.query.pageIds(Seq(1L))`, a record built with a
`Long`), the expectations of the specs written typed, and the whole build green (`scalafmtCheckAll
scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`).

## Step 2: the generated request classes

Two pull requests, each the generator with the regenerated files and the hand-written call sites
the new types force to change. **This is an exception to CLAUDE.md's rule for the generated set**
(the generator and its files in one pull request, the hand-written code that uses them in the next),
granted by the owner for these two pull requests: with no `Int` or `Long` overload to bridge them,
the build would not compile between the two halves. The hand-written part is held to mechanical
edits the new types force (`.namespace(6)` becoming `.namespace(Namespace.File)`, a `.value`
dropped), with no new logic; the first of the two adds a line to CLAUDE.md's "Pull requests" that
records the exception and its reason.

- **2a. Namespaces.** `paraminfo` already marks a namespace parameter with the kind `namespace`, so
  the generator (`ScalaParam`, which maps it to `Int` today) maps it to `title.Namespace` with no
  new data. Its examples (`ModuleRegistryExamples`) and `Snippet.render` write `Namespace(n)`, or
  the constant's name for a core namespace (`Namespace.File`). `namespaceAll()` stays as it is.
- **2b. Ids.** A snapshot types an id only as `integer`, so a hand-kept name file says which
  parameters are which id, as `open-enums.tsv` says which enumerations are open:
  `codegen/src/main/resources/id-params.tsv`, one line per parameter, `{module path or *}`,
  `{unprefixed name}`, `{type}` (`*  pageids  PageId`, `query+revisions  startid  RevisionId`, …),
  read for every set (core and both packs). A line whose parameter a set lacks, or that is not an
  `integer`, fails the generation with a `GenerationError`, as the other name files do
  (`NameFilesSpec`). So that a new id parameter is not missed silently, a spec lists every
  `integer` parameter whose name ends in `id` or `ids` and is neither in the file nor in a short
  list of the kinds left out (`rcid`, block and filter ids, …). The generated examples and
  `Snippet.render` write `PageId(123)` for them.

`mwx` is not affected: its words are the wire's.

## Follow-up: the response side's metadata (an investigation, after step 1)

Step 2 gives the request side's metadata the types; the response side has metadata too, and none of
it knows which value is an id. A field of a selection knows its wire key (`Fields.required(label,
gate, key)`), the response oracle writes a schema per module (`oracle/SchemaRenderer`) and the
version scan compares key paths (`ScanShapes`), and none of them records a key's Scala type, so a
binding that reads `parentid` as a `Long`, or a `userid` as a `RevisionId`, is caught only by a
reviewer. Owner's request: an investigation, after step 1, of where that knowledge belongs and
what it would check, for example:

- a check over every binding's fields that a field read from a known id key (`pageid`, `revid`,
  `parentid`, `userid`, `logid`, `ns`, and their prefixed forms) has the matching type, perhaps
  from one table shared with step 2b's `id-params.tsv`;
- the type of each field in the oracle's schemas and in the scan's shapes;
- whether `apidocs` should describe the response side at all (today it describes requests only);
- **matching the response to MediaWiki's database schema** (owner's idea). MediaWiki describes its
  tables in an abstract, machine-readable schema (`tables.json`, beside each extension's own;
  [Manual:Database layout](https://www.mediawiki.org/wiki/Manual:Database_layout)): each column's
  type, whether it may be null, its default. If each response key were tied to the column it comes
  from (`revid` to `rev_id`, `parentid` to `rev_parent_id`), that schema would describe the data:
  which keys are ids of which kind, which are numbers, timestamps or flags, and which may be empty.
  What the investigation must settle: where the tie between a key and a column comes from (it lives
  in each API module's PHP, not in any recorded metadata, so a hand-kept table or one read from the
  source), how a column's kind of id is known (the schema declares no foreign keys: a few dozen of its
  400 columns name the column they refer to in their comments, "Key to page_id", the rest only by
  their names, which do not always say it: `rc_cur_id` holds a page id), how this fits the shared model's records (`record`,
  which the architecture already means a database reader to produce), and what it does not settle:
  whether the server omits a key is decided by the API code, not the table, so it does not replace
  reading the PHP for `Option`.

Its outcome is a short design of its own; nothing of it is built in step 1 or step 2.

## Continuation: names, titles and sums (owner, 2026-12-24)

The owner took these after the ids, with the response side's metadata
([its design](2026-12-24-response-metadata-design.md)) and its follow-ups; each step is a pull
request with a short design of its own.

### Decided

- **Sums are tagged, never unions of opaque types.** An opaque type is its representation at run
  time, so `PageId | RevisionId` cannot be matched; where a value's kind depends on something else
  it is an enum whose case names the kind, and a setter takes a union of exactly the case classes
  its parameter allows (case classes are distinct at run time). First cases: `revisiondelete`'s
  `type` with `ids` (revisions, deleted revisions by timestamp, log entries), a recent change by
  its `type`, `query+revisions`' `diffto` (a revision id or `prev`, `next`, `cur`), and `compare`'s
  pairs of exclusive sides (`torev` or `torelative`, and the same for `from`).
- **Users:** `UserName` (an opaque type; equality reads `_` as a space, as `title.UserName.same`
  does today), and `UserTarget`, a sealed type of `Name`, `Ip`, `Range`, `Id` (`#123`), `Temp` and
  `Interwiki`. `paraminfo` gives each `user` parameter the forms it takes (its `subtypes`, 37
  parameters), so the generator types every such setter exactly, with no hand-kept table:
  `block`'s `user` takes a name, an address, a range or an id, `globaluserinfo`'s a name.
  Done (2026-12-24, [the users design](2026-12-24-user-names-design.md)): its first pull
  request holds the types (in `mediawiki4s-model`'s package `user`, with `UserTarget.parse`), the
  answers' users as `UserTarget.Actor`, the account names as `UserName`, the hand-written entry
  points and the bots; its second the typed setters (each `user` setter takes the forms of its
  `subtypes`), the docs resource's `userTypes` and `Snippet`'s user values.
- **Titles:** `PageTitle` (the prefixed title as the wiki writes it), `FileTitle` and
  `CategoryTitle` as its subtypes (`opaque type FileTitle <: PageTitle`), and the unprefixed
  `FileName` and `CategoryName`. A parameter's form comes from a hand-kept `title-params.tsv`
  (about 95 core parameters are plain strings; `paraminfo`'s `title` type covers only 26, nearly
  all `returnto`), with a completeness test as `NameFilesSpec` has for ids. A literal is built
  with canonical prefixes, which every wiki accepts: `File("Example.jpg")`,
  `Category("Example files")`. A title read from an answer is narrowed exactly by the row's `ns`
  (`title.asFile`) when the row carries one; a title without `ns` stays a `PageTitle` as the wiki
  wrote it: a language link's title (`prop=langlinks`, `lang` and `title` only) names a page of
  another wiki, and narrowing it needs that wiki's site info, which nothing here fetches. One built
  from a localised literal needs site info (`TitleCodec`) too.
- **No type for talk pages or user pages:** no parameter takes only those. Functions instead:
  `talk` and `subject` over the namespace and the text; `UserName.page` and `talkPage` (canonical
  `User:` and `User talk:`), and `title.user`, the `UserTarget` (`Name` or `Ip`) a page in the
  namespaces 2 or 3 belongs to, the text before the first `/`.
- **As strict as ids:** no `String` overload; a literal is written through its type.
- **Order:** the response check with the shared vocabulary of kinds; the remaining id kinds
  (`NameFilesSpec`'s `LeftOut`); users and the user sum; titles; the tagged sums of `revisiondelete`
  and recent changes; then the link graph in `apidocs`, chaining in `mwx` and a pipeline API in the
  library, both consumers wanted; beside them the generated response tests, a binding's draft from
  the oracle's schema, and fixtures from the container (the response-metadata design's follow-ups).

### Decided: either form passed, the right one sent

A parameter takes one form (`titles`, `cmtitle` and `imageinfo` the prefixed title, `upload`'s
`filename`, `aifrom` and `acfrom` the unprefixed name), and answers give both (`allcategories`
names, `prop=categories` titles). A setter takes either form and sends the one its parameter
needs, chosen when the code compiles:

```scala
trait FileForm[A]:
  def name(a: A): FileName     // "Example.jpg"
  def title(a: A): FileTitle   // "File:Example.jpg"

given FileForm[FileName]       // title adds "File:"
given FileForm[FileTitle]      // name drops "File:"

UploadParams(fileTitle)                       // filename=Example.jpg
CategoryMembersParams().title(categoryName)   // cmtitle=Category:Example files
wiki.query.titles(fileName)                   // titles=File:Example.jpg
```

- A type class, not a union: an opaque type is its string at run time, so a setter taking
  `FileName | FileTitle` could not tell the two apart. `CategoryForm` is the same for categories;
  a page parameter takes every form through a given that turns a name into its prefixed title.
- Exact because `FileTitle` and `CategoryTitle` hold one canonical form, the English prefix:
  a literal gets it from its constructor, a title read from an answer has its prefix rewritten when
  decoded (exact where the row carries `ns`; a title without one, such as a language link's, stays
  a `PageTitle`). A conversion adds or drops a fixed prefix and depends on
  no rule a wiki configures; every wiki takes the canonical prefixes, and `Файл:X.jpg` from a
  Ukrainian answer equals `File("X.jpg")`, as a value and as a map key.
- A plain `String` still does not compile: there is no given for it.
- Costs: a title read from an answer shows `File:X`, not the wiki's `Файл:X` (a bot that writes
  text for people formats it through `TitleCodec`); a setter of either form has a type parameter
  (`def filename[A: FileForm](file: A)`); a varargs call takes one type, so a mixed list converts
  each item; a `PageTitle` built from a localised literal becomes a `FileTitle` only through site
  info.
- Extensible: a namespace whose pages have a name form gets its title subtype and a given pair in
  the same way. `UserTitle <: PageTitle` with `UserName` is the first candidate, kept for when a
  use asks for it (no parameter takes only user pages today): `UserName("Example")` to
  `User:Example` is exact, while a subpage's title (`User:Example/sandbox`) gives its owner's name,
  so that direction is a lookup, not a reversible form, and a `UserForm` must say so.

### Decided: each type names its MediaWiki counterpart

MediaWiki's own words differ by layer: the API's `title` is the prefixed text, core's
`File::getName()`, `Category::getName()` and `User::getName()` the unprefixed name (`upload`'s
`filename`, a file answer's `name`), and the database's `page_title` the unprefixed text beside
`page_namespace` (core's `Title::getText()`); the API's help says "title" for both forms
(`allimages`' `aifrom`, "the image title", takes a name). The types follow the API for titles and
core for names, and each type's scaladoc names its counterparts. The unprefixed text of a page in a
given namespace (`apfrom`, `apprefix`, `page_title`), if it is typed later, is `TitleText`, after
`getText()`, not `PageName`, which the wikis read both ways (`{{PAGENAME}}`).

## Known costs

- Tests wrap every literal id (`Article(PageId(2), "…")`); in #58 that was about 130 places for one
  type in two projects. A test helper per spec may shorten it; that is the builder's.
- Until step 2, hand-built generated params take `.value` (above).
- `-Wtostring-interpolated` (the bots' main code) does not warn on a bare opaque id interpolated
  into a string, only on a wrapped one (`s"${Option(id)}"`), as a probe on the `PageId` pull request
  showed. The bots still write `id.value` in their strings (CLAUDE.md's code style), so the text
  shows the number whatever the id's `toString` becomes.

## Left to the builder

- How `optionalId` sees 0 in an id type (above).
- Where `pageviews`' array wrapper (`PageId.all`, a view of an `Array[Long]` as ids) goes once the
  type moves to `model`.
- How `Snippet.render` and the generated examples learn which parameter takes which id type in
  step 2 (from `id-params.tsv` through the docs resource, or otherwise). Built: the generator
  writes each parameter's `idType` into the docs resource, which `apidocs` reads as
  `ParamDoc.idType`.
- Test helpers, if any.
- The exact list of `id-params.tsv`, read from the snapshots, and of the kinds the spec leaves out.
  Built: the list is `codegen/src/main/resources/id-params.tsv`, and the kinds left out are
  `NameFilesSpec`'s `LeftOut` table, each with its reason.
- Whether a binding's convenience keyed by an id gains an overload or only changes its type
  (typed only, by the owner's decision: no `Long` overload stays).
