# Titles

Date: 2026-12-24. Status: approved by the owner on 2026-12-24 (two pull requests, the exception extended to the second). The fourth step of the order the owner
set in the opaque-ids design (`2026-12-22-opaque-ids-design.md`, "Continuation: names, titles and
sums"), which decided the title types, the type class that lets a setter take either form, and the
names of the types. This design adds what the owner decided on 2026-12-24 while it was written:
two pull requests, the second under the generated-code exception; the dump readers typed too;
a dump run's titles read through the run's own site info.

## Intent

A title is a `String` everywhere in the library: a prefixed title (`File:Example.jpg`), a file's
name (`Example.jpg`), a category's name, the text of a title without its namespace (a dump's
`page_title`), a section heading and a sort-key prefix look alike to the compiler, and a parameter
that wants one form silently gets another (`upload`'s `filename=File:Example.jpg` is refused by the
wiki, `cmtitle=Example files` lists the main-namespace page). Give each form its type, let a setter
take any form it can convert exactly and send the one its parameter needs, read every title of an
answer as its type, and type the titles of the dump tables, so a title read from a dump can be
asked of the API without a hand-made prefix.

## Decided by the owner

From the opaque-ids design (2026-12-24):

- `PageTitle`, the prefixed title as the wiki writes it; `FileTitle` and `CategoryTitle` its
  subtypes (`opaque type FileTitle <: PageTitle`), always held with the canonical English prefix
  (`File:`, `Category:`), which every wiki accepts; `FileName` and `CategoryName`, the unprefixed
  names (core's `File::getName()`, `Category::getName()`).
- A literal is built with the canonical prefix: `File("Example.jpg")`, `Category("Example files")`.
- A title read from an answer is narrowed exactly by the row's `ns` when the row carries one; a
  title without `ns` (a language link's) stays a `PageTitle`; a localised literal narrows only
  through site info (`TitleCodec`).
- Either form passed, the right one sent: `trait FileForm[A] { def name(a: A): FileName; def
  title(a: A): FileTitle }` with givens for `FileName` and `FileTitle`, the same `CategoryForm`,
  and a page parameter taking every form through a given that turns a name into its prefixed
  title. A type class, not a union (an opaque type is its string at run time). A plain `String`
  does not compile.
- A parameter's form comes from a hand-kept `title-params.tsv`, with a completeness test as
  `NameFilesSpec` has for ids.
- No type for talk pages or user pages: functions instead, `talk` and `subject` over the
  namespace and the text, `UserName.page` and `talkPage` (canonical `User:` and `User talk:`), and
  `title.user`, the `UserTarget` (`Name` or `Ip`) a page in the namespaces 2 or 3 belongs to (the
  text before the first `/`).
- As strict as ids: no `String` overload. Plain strings at the conveniences stay an option for
  later (the users design, "An option to look at later").
- The unprefixed text of a page in a given namespace is `TitleText` (after core's
  `Title::getText()`), not `PageName`.

Added on 2026-12-24:

- Two pull requests; the owner's exception to "generated code in a pull request of its own"
  extended to the second (see "Pull requests").
- The dump readers are typed in this step, not left as `String`.
- A dump run's own site info (its `namespaces` job) makes a dump title into a `PageTitle`
  offline, so the dump readers need no network for it.

## What the sources say (read 2026-12-24)

- The API writes every title prefixed, in the wiki's language, with spaces (`ApiQueryBase::
  addTitleInfo`: `$title->getPrefixedText()`), and the namespace beside it as `ns` where the module
  gives one; `prop=categories` rows are always in namespace 14 and `prop=images` rows in 6; a
  language link's `title` is the other wiki's prefixed text, with no `ns`.
- `paraminfo` types only 3 core parameters `title` (and 23 of Wikibase, all naming pages of other
  wikis, sitelinks); about 96 core parameters that name a title, a name, a text or a prefix are
  plain `string`s, so the form cannot come from `paraminfo` as the users' `subtypes` did.
- A dump table keeps a title as `{x}_namespace` with `{x}_title`, the text without its prefix and
  with underscores (`page`, `redirect`, `linktarget`, `protected_titles`, `globalimagelinks`), a
  category's name in `category.cat_title` and the older `categorylinks.cl_to`, a file's name in
  `image.img_name` and `globalimagelinks.gil_to`, and another wiki's prefixed title in
  `langlinks.ll_title` (with spaces) and `iwlinks.iwl_title` (as the link was written, with
  underscores, which `iwbacklinks` and `iwlinks` compare as given: those two and their `title`
  parameters stay `String`s).
- Every run on dumps.wikimedia.org has a `namespaces` job writing
  `{db}-{date}-siteinfo-namespaces.json.gz` (ukwiki's of 2026-11-01: 9,406 bytes), the API's
  `meta=siteinfo` answer in the older JSON form (`*` for a name) with `general`, `namespaces`,
  `namespacealiases` and `magicwords`; a wiki's own namespaces carry their local name as their
  canonical one (ukwiki's 100, `Портал`). It is listed in the run's `dumpstatus.json` with its size
  and SHA-1, as the tables are.
- A `pageview_complete` row and the page-views REST API give the prefixed title in the wiki's
  language with underscores.

Sources: https://github.com/wikimedia/mediawiki/blob/master/includes/Api/ApiQueryBase.php,
`includes/Title/Title.php`, `includes/FileRepo/File/File.php`, `includes/Category/Category.php`
(same repository and branch); https://dumps.wikimedia.org/ukwiki/20261101/dumpstatus.json;
https://www.mediawiki.org/wiki/Manual:Database_layout.

## The types (author's calls, for the owner to check)

In `mediawiki4s-model`, package `title`, beside `Namespace`, `Title` and `TitleCodec`:

```scala
opaque type PageTitle = String           // PageTitle("Main_Page") == PageTitle("Main Page")
opaque type FileTitle <: PageTitle = String       // always "File:…"
opaque type CategoryTitle <: PageTitle = String   // always "Category:…"
opaque type FileName = String            // "Example.jpg"
opaque type CategoryName = String        // "Example files"
opaque type TitleText = String           // the text after the prefix, as `page_title` with spaces

object PageTitle:
  def apply(text: String): PageTitle     // every `_` a space, nothing else folded
  extension (t: PageTitle)
    def value: String
    def asFile(ns: Namespace): Option[FileTitle]          // Some when ns == File: prefix rewritten
    def asCategory(ns: Namespace): Option[CategoryTitle]  // the same for Category
object File:     def apply(name: String): FileTitle       // File("Example.jpg") is "File:Example.jpg"
object Category: def apply(name: String): CategoryTitle
object FileName:     def apply(name: String): FileName   // and .title: FileTitle
object CategoryName: def apply(name: String): CategoryName
object TitleText:    def apply(text: String): TitleText  // every `_` a space

trait FileForm[A]:     def name(a: A): FileName;     def title(a: A): FileTitle
trait CategoryForm[A]: def name(a: A): CategoryName; def title(a: A): CategoryTitle
trait PageForm[A]:     def title(a: A): PageTitle
// givens: FileForm for FileName and FileTitle, CategoryForm for CategoryName and CategoryTitle,
// PageForm for PageTitle (its subtypes too), FileName and CategoryName
```

- **Construction reads `_` as a space and folds nothing else**, as `UserName` does: the first
  letter's case is the wiki's rule (`$wgCapitalLinks`, per namespace), which only site info knows.
- **The canonical form of `FileTitle` and `CategoryTitle` makes conversions exact**: a name gains
  or loses a fixed prefix, whatever the wiki, and `Файл:X.jpg` read from a Ukrainian answer with
  `ns` 6 equals `File("X.jpg")` as a value and as a map key. A `PageTitle` keeps the wiki's own
  prefix: `PageTitle("Файл:X.jpg") != File("X.jpg")` (the design's accepted cost).
- **Narrowing is explicit and exact**: `asFile(ns)` drops the text up to the first `:` and adds
  `File:` only when the row's namespace is `File`. A title without a namespace narrows only through
  `TitleCodec` (below).
- **Equality** compares within the family: a `CanEqual[PageTitle, PageTitle]` given covers the
  subtypes (`CanEqual` is contravariant), and `FileName`, `CategoryName` and `TitleText` each
  compare only with themselves.
- **`Title`** (the parsed form: namespace, text, fragment, interwiki) keeps its shape, its `text`
  becoming a `TitleText`. It gains `user: Option[UserTarget]` (namespaces 2 and 3: the text before
  the first `/`, `UserTarget.Ip.parse` else a `Name`), and `talk` and `subject` (the namespace's
  pair: an even namespace's talk is the next, `Special` and `Media` have none).
  `UserName.page: PageTitle` and `talkPage` give `User:{name}` and `User talk:{name}`.
- **`TitleCodec`**, built from a `SiteInfo` as today, gains the conversions that need the wiki's
  own names:
  - `title(ns: Namespace, text: TitleText): Option[PageTitle]` (`None` for a namespace it does not
    list; amended in the second pull request), with the wiki's local prefix (none for the
    main namespace);
  - `read(text: String): Either[TitleError, Title]` (today's `parse`, which stays), and
    `asFile(t: PageTitle): Option[FileTitle]` and `asCategory`, reading a localised or aliased
    prefix;
  - the scaladoc says that a `PageTitle` built from it is what the wiki itself writes.

## Answers

Every title an answer gives becomes typed. A field labelled `title` beside a field labelled `ns`
stays two fields (the namespace a `Namespace`, the title a `PageTitle` as written); the caller
narrows with `title.asFile(ns)`.

- **One namespace only**, rewritten to the canonical prefix when decoded: `Categories`' `title`
  (`CategoryTitle`), `Images`' rows (`FileTitle`), `ImageInfo.history`'s title, `ParsedCategory`'s
  `category` (`CategoryName`, the API gives the name without prefix), the Wikimedia pack's
  `PageImages.name` (`FileName`), `UploadResult`'s file names (`FileName`).
- **Any namespace**, `PageTitle` as written: `PageLink`, `PageEntry`, `CategoryMember`,
  `EmbeddedInPage`, `Backlink`, `BacklinkWithVia`, `DeletedPage`, `PageRevisions`, `ParsedLink`,
  the `title` fields of `AllRedirects`, `UserContribs`, `RecentChanges`, `LogEvents`, `Search`
  (and its `redirecttitle`), `Parse`, `Compare` (`fromtitle`, `totitle`), the results of the writes
  (`EditResult`, `MoveResult` with its talk and subpage moves, `DeleteResult`, `UndeleteResult`,
  `ProtectResult`, `PurgeResult`), the Wikimedia pack's `GlobalUsage` and `AbuseLog` titles, the
  Wikibase pack's `WbSearchHit.title` and `EntityLookup.MissingTitle`, the engine's `PageResult`
  titles and `TitleMap` (`resolve` and `path` take and give `PageTitle`).
- **Another wiki's title**, `PageTitle` as written: `LangLinks`' `title`, `GlobalUsage`'s rows.
- **`record`**: `PageRecord.title` and the file records keep their `Title`, whose `text` is a
  `TitleText`.
- `sectiontitle`, sort keys, sort-key prefixes and interwiki prefixes are not titles and stay
  `String`.

## The response checks (author's call)

`query.ValueKind` gains the six title kinds, and `id-keys.tsv` gains a line for each selection
field that reads a title (its type the kind's name), so `IdKeyCheck` fails for a title key read as
a `String` as it does for an id: a key named `title` or ending in `title` (`fromtitle`,
`redirecttitle`), less its `LeftOut` entries with their reasons (`sectiontitle`, a heading). The
file keeps its name; its header says it now covers titles.

## Hand-written entry points

Each takes the form its parameter needs, through the type class where more than one form converts
exactly:

- `wiki.query.titles[A: PageForm](titles: Seq[A])`, `wiki.pages.text`, `texts`, `exists` (now a
  `Map[PageTitle, Boolean]`), `save`, `edit` and `addSection`: `PageTitle`.
- `Move(from, to, reason)`, `Delete`, `Undelete`, `Protect`, `Purge.titles`, `Backlinks`,
  `EmbeddedIn`, `Revisions.history`, `historyWithPage`, `Parse.page` and `fromWikitext`,
  `Info.toRecord`: `PageTitle`.
- `CategoryMembers[A: CategoryForm](category: A)` (it sends the title), `ImageInfo.history[A:
  FileForm](file: A)`, `Upload`'s file (it sends the name).
- `AllDeletedRevisions.ofPage(ns, title)`: `(Namespace, TitleText)`.
- The session's `assertuser` is untouched (a user, not a title).

In the first pull request the generated setters are still `String`, so these entry points pass
`.value`; the second pull request removes it. `wiki.query.titles` is the exception (author's call):
the generated typed examples (`CoreTypedExamples.scala`) call it nine times with a string, so it
changes in the second pull request, with `Snippet.typed` and the regenerated examples, and the
first pull request leaves every generated file as it is.

## The generated setters

`codegen/src/main/resources/title-params.tsv`: `{module path or *}`, `{unprefixed name}`,
`{form}`, for every set, the forms:

| Form | Setter takes | Sends |
|---|---|---|
| `page` | `[A: PageForm]` | the prefixed title |
| `file-title` | `[A: FileForm]` | `File:` and the name |
| `file-name` | `[A: FileForm]` | the name |
| `category-title` | `[A: CategoryForm]` | `Category:` and the name |
| `category-name` | `[A: CategoryForm]` | the name |
| `text` | `TitleText` | the text |

- A multi-value parameter takes varargs of one `A` (a mixed list converts each item first; the
  subtypes of `PageTitle` mix freely). The forms are contravariant (`PageForm[-A]`), so a list
  of `PageTitle` and `FileTitle` infers `A = PageTitle` and takes its form. Such a setter carries
  no `@varargs`: Scala 3.9.0 refuses it when the repeated parameter is followed by the `using`
  clause, and with the clause first the type is not inferred before the given is chosen (both
  compiled on 2026-12-24). Java callers are left to the planned Java facade.
- Position parameters of a list in one namespace (`apfrom`, `apto`, `arfrom`, `alfrom`, …) are
  `text`; in `allimages` and `allcategories` they are `file-name` and `category-name`; a prefix
  (`apprefix`) is not a title and stays `String`.
- The Wikibase pack's `title`-typed parameters are `page` (pages of other wikis, as written).
- A line for a parameter that is not a `string` or `title`, two lines for one parameter, and an
  unknown form fail the generation with a `GenerationError`, as `id-params.tsv` does.
- **Completeness:** `NameFilesSpec` fails for a `string` or `title` parameter of any set whose
  name is `title`, `titles`, `from`, `to`, `target`, `page`, `filename` or `prefix`, or ends in
  `title`, `titles`, `from` or `to`, that has neither a line nor an entry of its `LeftOut` table
  (with the reason: a sort-key prefix, a section heading, a user, an interwiki prefix, a message
  name of `allmessages`).

## The docs and the snippets

The docs resource gains each title parameter's form (`titleForm`), `apidocs`' `ParamDoc` reads it
(`Option[TitleForm]`, an unknown name failing the read), and `Snippet` writes a title value as its
type: `PageTitle("…")` for `page`, `FileName("…")` or `File("…")` for the file forms as the value
is written, the same for categories, `TitleText("…")` for `text`, each type imported once; a value
with `_`, which the constructor would change, stays a `.param` pair, so `ExamplesSpec` keeps
building every example exactly. `Snippet.typed` writes `wiki.query.titles(PageTitle("…"), …)`;
a title with `_`, which the typed call cannot send as written, stays raw with the existing reason
`NotTyped.Changed` (author's call: no new case, no new allowed difference in `TypedExamplesSpec`).

## The dump readers

- **Columns** (`table-columns.tsv` gains the kinds `title-text`, `file-name`, `category-name` and
  `page-title`; `TableRenderer` writes their types): `page_title`, `rd_title`, `lt_title`,
  `pt_title` and `gil_page_title` are `TitleText`; `cat_title` and `cl_to` `CategoryName`;
  `img_name` and `gil_to` `FileName`; `ll_title` and `iwl_title` `PageTitle` (another wiki's,
  as written). `gil_page_namespace` (a namespace's local name as text) stays `String`.
- **The run's site info**: `DumpRun.titleCodec` (lazy, read once) builds a `TitleCodec` from the
  run's `{db}-{date}-siteinfo-namespaces.json.gz`, read with a reader of the older JSON form; a
  `DumpStore` downloads and checks it beside the status like a table's file, and `DumpFolder`
  opens it offline. A folder without it fails only when a codec is asked for, with `NoFile` naming
  the file; columns read as before.
- **`PageIndex`** is keyed by `(Namespace, TitleText)`; `PageRow.title` and `RedirectRow`'s target
  are `TitleText`; `path` and `resolve` take and give them, and the run's codec gives a row's
  `PageTitle`.
- **`CategoryGraph`**: a category is a `CategoryName` (`category(name)`, `title(node)` its
  `CategoryTitle`), an article (main namespace, no prefix) a `PageTitle` (`articleTitle`).
- **Stored forms stay as they are** (author's call): the `CategoryGraph` file, `PageIndex`'s
  keys, `PageTable`'s bytes, `SliceStore`'s counts and the popular bot's `RedirectStore` keep the
  text with underscores, so no file version or counting format changes and no cache is dropped;
  every typed value handed out is made through its constructor (no cast), so it equals a literal
  and keys a map alike. The underscore is replaced where the text is decoded (in the bytes, before
  `PageTable` makes its `String`, so a title costs the one string it costs today).
- **`tables`** (author's call, first pull request): `Cell.PageLink`'s title is a `PageTitle`, the
  prefixed title it holds today, beside its namespace; a `TitleText` would leave `WikiTable` and
  `HtmlTable` unable to write a wiki's own prefix, which `tablesCore` has no site info to know.
- **`pageviews`**: `PageViews.title`, `PageTable`'s titles, `TopPage.title` and
  `PageviewsApi.article`'s title are `PageTitle` (the rows' prefixed text, `_` read as a space; the
  arrays keep their bytes, so `PageTable` costs nothing more).

## Pull requests

1. **The types, the answers, the hand-written entry points, `pageviews` and the bots.** Nothing
   generated changes: the setters stay `String` and the call sites pass `.value`; the dump tables
   stay as they are. The bots follow the types wherever they cross the library (the popular bot's
   rankings, review table and cards, the oversight bot's ports and plans, the metrics bot's reads),
   reading a title from a file or a command line through the constructors.
2. **The generated setters and the dump tables**, under the owner's exception: `title-params.tsv`,
   the generator, the regenerated sets, the docs resource's `titleForm`, `apidocs`' reading and
   `Snippet`'s writing of a title (without which the regenerated examples would not compile), the
   call sites the typed setters force (the `.value`s of the first pull request removed);
   `table-columns.tsv`'s title kinds, `TableRenderer`, the regenerated `dumps.tables`, the run's site
   info, `PageIndex`, `CategoryGraph` and the popular bot's dumped redirects; `wiki.query.titles`
   with `Snippet.typed` and the regenerated typed examples. CLAUDE.md's
   "Pull requests" records the extended exception in this pull request.

The topics branch (another agent's) reads `CategoryGraph`'s titles: whichever of the two lands
second takes the other with `git merge origin/main` and adapts those call sites.

Amended in the second pull request: `CategoryGraph`'s titles and `categorylinks.cl_to` stay
`String`s there, since the topics tool's next branch, in flight, reads and changes them; typing
them (the graph's API and `cl_to` as a `CategoryName`) is a follow-up of its own once that branch
has landed ([done on 2026-12-31](2026-12-31-category-graph-titles-design.md)). `iwlinks.iwl_title` and the `title` parameters of `iwbacklinks` and `iwlinks` stay
`String`s: MediaWiki compares those with the stored link as written, with underscores.

## Non-goals

- `UserTitle` (kept for when a use asks), types for talk pages.
- Validation in the constructors (the wiki refuses a bad title, as it refuses a bad id).
- Typing `sectiontitle`, sort keys and prefixes.
- `String` overloads at the conveniences (the owner's option for later).

## Approaches

For the dump titles:

1. **`TitleText` columns and the run's own site info** (chosen by the owner): a column is typed by
   what the table holds, and the run's `namespaces` file makes a `PageTitle` exactly, offline, for
   every namespace including the wiki's own.
2. Columns as `PageTitle` built from canonical English prefixes: impossible for a wiki's own
   namespaces (their names are local) and would need the namespace column inside every title
   column's reader.
3. Readers that fetch the wiki's site info from the API: exact, but `DumpFolder` would need the
   network, which it was built to avoid.

For the pull requests: two (chosen by the owner), as for users; one pull request was the
alternative, with the same exception over all of it.

## Left to the builder

- Each type's scaladoc names its MediaWiki counterparts (`Title::getPrefixedText()`,
  `Title::getText()`, `File::getName()`, `Category::getName()`, the dump columns).
- Whether `File` and `Category` live as objects in `title` (a caller importing `title.*` and
  `java.io.File` renames one) or as `FileTitle(…)` and `CategoryTitle(…)` beside them; the design
  names the literal `File("…")`.
- The reader of the older JSON form of site info (core's `SiteInfo.read` reads the current one).
- How `PageIndex` keeps its keys without a second copy of each title.
