# Found pages read plain: decode once on the merged page, a slice row for the rest

## Intent

`Info.default` reads `touched`, `lastrevid`, `length`, `contentmodel` and `pagelanguage` as
`Option`, although MediaWiki sends each of them for every page that exists. A caller writes
`lastrevid.fold(…)` for a value that is always there. The cause is in the query engine, not in
`Info`: it decodes each answer's piece of a page, and a piece can lack those keys (an answer that
continues another module; a page that ends missing). CLAUDE.md lists it as a known gap.

The rule for response types (CLAUDE.md) says a field is `Option` only when the server can omit it
for a selected prop. For a page that exists, it cannot omit these. This design makes the engine able
to say so: a `Found` page's row holds them plain; data that really can lack them (one answer's slice,
a page that does not exist here) has a row type of its own.

## Goals

- On a `Found` page from `pages` or `batches`, a field the server sends for every existing page is
  plain: `Info.default`'s `touched: Instant`, `lastrevid: RevisionId`, `length: Int`,
  `contentmodel: String`, `pagelanguage: String`, and any other field the PHP source shows is always
  sent for a selected prop of an existing page.
- A `Known` page (missing here, known to the wiki: chiefly a file of a shared repository such as
  Commons, asked on a local wiki) keeps typed props, its page fields `Option`.
- `fragments` gives a type of its own, so code written for complete pages does not compile on
  slices, and slices say in their type that any field may be absent.
- One way of joining a page's answers, not two: the per-module `merge` goes.

## Non-goals

- The duplicate pages across chunks (`pages` emits a page once per chunk of an explicit page set):
  unchanged, its known gap stays.
- When pages are emitted: still at `batchcomplete`, the next chunk asked only after it; continuation
  tokens (`mediawiki4s-batch`, `/partial`) unchanged.
- Fields whose absence means something (`PageImages`' image, `Extracts`' text, `CategoryInfo` on a
  page that is not a category, `talkid`): they stay `Option`. (`displaytitle`, first listed here,
  became plain: the plan's reading of `ApiQueryInfo` found it written for every page whenever
  `inprop=displaytitle` is asked.)
- The records in `model` (`PageRecord.latestRevId` and the rest stay `Option`, since other sources
  produce them); `Info.toRecord` fills them from plain values.

## Anti-goals

- A plain field that can be absent on a `Found` page: a decode failure on a real answer is worse
  than an `Option`. Each field made plain is justified from MediaWiki's PHP source in its scaladoc,
  as the rule for response types asks.
- A second type parameter that callers must write in ordinary use: `.pages.all`,
  `.pages.foldLeft`, `collect { case Found(…) => }` infer it.
- Holding more of a batch in memory than today.

## How it works today

`QueryRun.addPage` decodes every module on every answer's page object
(`props.map(m => m.decode(page))`) and joins the decoded values of one page with each module's
`merge`; beside them it keeps the page's raw JSON joined by `mergeRaw` (an array key appended, any
other key kept from the first answer that has it). At `batchcomplete`, `results` classifies each page
on its merged raw JSON (`PageResult.fromPage`) and gives `Found` and `Known` the merged decoded row.
`fragments` runs the same `add` on one answer and emits its pages unmerged, as `PageResult`s of the
same row type. Every `merge` in the code (17 prop modules, the packs' included) is either an append of
array rows (`SelectedRows`, `FixedRows`) or a field-wise first-wins (`Fields.merge`, `CategoryInfo`,
`Extracts`), which is what `mergeRaw` already does to the raw JSON.

## Approaches

- **A. Decode once, on the merged page, when the page ends `Found`** (chosen by the owner). The
  engine already holds the merged raw page; decoding it once at `batchcomplete` sees every key the
  batch brought, so a field always sent for an existing page can be plain.
- **B. Different row types for `Found` and `Known`.** First presented as an alternative; it is part
  of A: without A nothing can be plain (a row filled answer by answer must keep `Option`), and with A
  a `Known` page still lacks `touched` and the rest, so it needs a row of its own.
- **C. Keep the row and add a "found" view** (`Info.toRecord`-like conversions with plain fields).
  No engine change, but the `Option`s stay wherever rows are read directly. Not chosen.

What a `Known` page carries (owner's choice: 1):

1. **The slice row**, every field `Option` that is not one already: typed props kept (a shared
   file's `imageinfo`), at the cost of a second type parameter on `PageResult` and `QueryBatch`.
2. Raw JSON only: one type parameter, but a shared file's `imageinfo` untyped.
3. `Known` folded into `Found`: the `Option`s back for everyone.

`fragments` gets a type of its own (owner's choice), carrying the slice row.

## The design

### When the engine decodes

- `pages` and `batches`: at `batchcomplete`, for each page, the engine classifies the merged raw page
  as today. A `Found` page's row is decoded once from it with each module's complete decoder; a
  `Known` page's with each module's slice decoder. Missing, invalid, special and interwiki pages carry
  no row, as today.
- `fragments`: each answer's page decoded with the slice decoders, nothing merged.
- `mergeRaw` is the one join. It relies on MediaWiki not sending a finished module again in a later
  answer of the same batch (`ApiContinuationManager` lists the finished modules in `continue` and
  skips them:
  https://github.com/wikimedia/mediawiki/blob/master/includes/api/ApiContinuationManager.php), so a
  non-array key comes once and an array key's parts are disjoint. The builder checks this holds for
  every prop module we bind, and pins it with a test per module (below).
- A decode failure of a page surfaces at `batchcomplete` instead of at the answer that carried the
  key, still naming the module and the page (`inModule`).

### `PropModule`

- `decode(page): R` reads a `Found` page's merged JSON, the complete row; it may require a key the
  server always sends for an existing page.
- `decodeSlice(page): P` reads one answer's page or a `Known` page; it tolerates every key's absence.
- `merge` is removed.
- The slice type travels with the module as a third type parameter,
  `PropModule[Name, R, P]`; `QueryBuilder[F, N, V, S]` tracks the slice types `S` beside `V`.
- For array modules (`SelectedRows`, `FixedRows`, `Revisions`, `ImageInfo`, …) `P` is `R`: the rows,
  empty when the key is absent. `BindingSupport` gives both decoders from one.

### The slice row of a selection

For a `Fields` row, the slice row holds every field as `Option`: any field (`A`, a flag's
`Boolean`, a `Vector`) becomes `Option[A]` (`None`: this answer or this page did not carry it). The
uniform rule is the author's call: it never states a value a slice did not carry, a flag's `false`
included.

Ruling (made while building it): a field that is `Option` already does not stay so; it becomes
`Option[Option[A]]` (`None`: not in this slice; `Some(None)`: carried as none). The slice row is
`SliceOf[N, V] = RowOf[N, Tuple.Map[V, Option]]` (`Row.scala`), given by `Fields.decodeSlice` with
the type member `Fields.Slice`. A match type that left `Option` fields as they are does not reduce
on the opaque ids (`PageId`, `RevisionId` are not provably disjoint from `Option`), so this is the
form. A slice cell is `None` when none of the field's keys is present and not `null`, else
`Some(read(obj))`; a `computed` field, which names no key, is always `Some(read(obj))`. The keys
travel in `Fields.Spec` (`keys`, empty for `computed`).

`PageImages` keeps `P = R` with `CategoryInfo` and `Extracts`: every field of its row already means
absence (no image, no address), so its slice reads as its row.

### Rows and results

- `PageResult[+R, +P]`: `Found(…, props: R, raw)`, `Known(…, props: P, raw)`; the other cases as
  today. `QueryBatch[+R, +P]`.
- `QueryBuilder` tracks the slice row beside the row; `pages: Pager[F, PageResult[Row, Slice]]`,
  `batches: Pager[F, QueryBatch[Row, Slice]]`.
- `fragments: Pager[F, PageFragment[Slice]]`, `PageFragment[+P]` a new case class holding one
  answer's view of one page, classified as that answer shows it: `PageFragment(page:
  PageResult[P, P])`, a found page's props read with `decodeSlice` too. Code that reads a
  `Found` of `pages` does not compile on a `PageFragment`.

### `Info` and the other selections

- `Info.default`: `contentmodel`, `pagelanguage`, `touched` (`Instant`), `lastrevid`
  (`RevisionId`, plain: an existing page has a latest revision) and `length` become plain; the
  flags stay flags. The builder reads `ApiQueryInfo::extractPageInfo` from REL1_35 to master (the
  versions `core` supports, docs/compatibility.md) for each, and for `url`'s three fields and `protection`'s two, making plain what the source always
  writes for an existing page; each field's scaladoc cites the method.
- `Info.toRecord` takes the plain row and fills `PageRecord`'s `Option`s with `Some`.
- The review covers the fields of the page object, whose `Option` the engine caused: `Info`,
  `CategoryInfo`, `PageImages` and `Extracts` (author's call). A field stays `Option` unless the
  source of every version from REL1_35 to master always writes it for an existing page. The array
  rows (`Revisions`, `ImageInfo`, `Categories`, `LangLinks`, `Redirects`, `GlobalUsage`, the link
  modules) are not reviewed: they arrive whole, their slice type is their row type, their `Option`s
  were decided from the PHP source under the existing rule, and their `Fields` values are shared
  with list and history bindings (`AllRevisions`, `AllDeletedRevisions`, `Revisions.history`,
  `ImageInfo.history`) this design does not touch.

## What it touches

- `core/query`: `PropModule`, `Fields`, `QueryRun`, `QueryBuilder`, `PageResult` (`PageFragment`),
  `QueryBatch`.
- Every prop module (13 in `core`, 3 in `ext-wikimedia`, through `BindingSupport` where they share
  it), `PageOps` (`text`, `texts`, `exists`, `revisionIds` match on `Found` and `Known`).
- `apidocs`: `Snippet.typed` writes `.pages.all` (unchanged); `TypedExamplesSpec` and
  `MinimalAnswers` must still decode (a minimal answer for `Info` must now carry the plain keys).
- The bots (35 uses of `.pages`, `.batches` and `PageResult` in their main code) and their specs.
- The response oracle (Container, run locally): `Claims.pages` decodes every page object of an
  answer with `decode`; it classifies the pages as the engine does and reads a page that is not
  `Found` with `decodeSlice`. Entries of `OracleTable` that accept `Info`'s fields as `NoneByValue`
  or `OmissionNotSeeded` go stale and are removed.
- Documents: CLAUDE.md (the query engine, "A `prop=` module" in "Adding a New API Action": `decode`
  reads a found page's merged JSON, `decodeSlice` tolerates absence, no `merge`; the known gap on
  `Info.default` removed), the architecture design's "Cross-project contract" (`pages`, `fragments`,
  `PageResult`), `docs/compatibility.md` (what "plain on a found page" promises).

## Tests that pin it

- An answer pair where the second answer continues `revisions` and its page object lacks `Info`'s
  keys: `pages` gives one `Found` whose `touched`, `lastrevid` and `length` are plain values
  (written typed: `val t: Instant = props.info.touched`).
- A shared file (`missing`, `known`, `imagerepository: shared`, an `imageinfo` array): `Known` with
  its `imageinfo` rows typed and `Info`'s slice fields `None`.
- `typeCheckErrors` is non-empty for reading `info.touched` as an `Instant` from a `PageFragment`,
  and for passing a `PageFragment` where a `PageResult` is expected.
- Per prop module, on its existing fixtures split into two answers: `decode(mergeRaw(a, b))` equals
  what `merge(decode(a), decode(b))` gave before the change (written as the expected row, since
  `merge` goes): the one join is exact for every module.
- A `Found` page whose merged JSON lacks a key made plain fails the step with a `DecodeError` naming
  the module and the page.

## Verification before the pull request opens (owner's choice)

- The offline build and tests (CI's commands).
- The response oracle run locally against the container on MediaWiki 1.47
  (`ResponseOracleSpec`, with `Claims.pages` changed as above): no finding beyond `OracleTable`,
  no stale entry.
- The version scan's response layer on 1.35 alone (`scripts/version-scan.sh response 1.35`), the
  floor `core` supports: no field made plain is reported absent on a found page. The versions
  between 1.35 and 1.47 are covered by the PHP source read for each field.
- Both runs' results go in the pull request's description.

## Order

Independent of the opaque-ids pull requests; it lands after the `UserId` pull request and rebases
over whichever id pull request is merged first. One pull request; no generated code changes.

## Left to the builder

- The slice type's carrier (member or parameter) and `Fields`' slice API.
- `PageFragment`'s exact shape, keeping it a distinct type from `PageResult`.
- Which fields of `Info`, `CategoryInfo`, `PageImages` and `Extracts` become plain, each from the
  PHP source of REL1_35 to master.
- Whether `inModule`'s message names the batch's answers when a decode fails at `batchcomplete`.
