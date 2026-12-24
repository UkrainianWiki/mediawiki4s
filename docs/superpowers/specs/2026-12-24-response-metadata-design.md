# The response side's metadata: which key is which id

Date: 2026-12-24. Status: the owner took the recommendations (2026-12-24). The investigation the opaque-ids design asks for
(`2026-12-22-opaque-ids-design.md`, "Follow-up: the response side's metadata").

## Intent

The opaque-ids design (docs/superpowers/specs/2026-12-22-opaque-ids-design.md, "Follow-up: the
response side's metadata") asks where the knowledge that a response key holds an id of a given kind
belongs, and what it would check. Step 2b gave the request side a hand-kept table,
`codegen/src/main/resources/id-params.tsv` (29 lines), and `NameFilesSpec` makes sure that no
id-like `integer` parameter is missed. The response side has no such table: a binding that reads
`parentid` as a `Long`, or `userid` as a `RevisionId`, compiles, passes its scripted spec (whose
fixtures hold the same numbers) and is caught only by a reviewer. This draft settles what exists,
what each place could check, and proposes the smallest check worth building.

## Findings

### Where a field's Scala type lives today

- A selection's field is built by `Fields.required[A]`, `optional[A]`, `optionalId[A]` (through a
  `Define[A, T]`, `core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/Fields.scala:177-230`),
  `flag` or `computed`. The type `A` is known where the field is written, and travels in the
  selection's type parameter `V` (`Fields[N, V]`); every public selection is also written out in
  the binding's source (`val ids: Fields["revid" *: "parentid" *: EmptyTuple, RevisionId *:
  Option[RevisionId] *: EmptyTuple]`).
- At run time a field is a `Fields.Spec(label, gate, read, keys)` (`Fields.scala:114`): the label,
  the gate and the wire keys survive, the type does not. Only `optionalId` takes an evidence,
  `IdNumber[A]` (`query/IdNumber.scala:8`), and uses it inside the reading function, out of reach.
- The type cannot be recovered at run time even in principle: an opaque id erases to `long`, so a
  class tag, Java reflection and the decoded value all see a `Long`, and a `PageId` read from
  `revid` is the same bits as a `RevisionId`. It can be recovered at compile time (the `V` of a
  statically known selection), but a check that finds the selections by reflection, as the oracle's
  `Claims.selections` does (`core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Claims.scala:77`),
  holds them as `Fields[Tuple, Tuple]` and has lost `V`. So the type must be recorded on the `Spec`
  when the field is built, or the check reads source.
- The codegen already has the vocabulary: `IdKind` (`codegen/.../codegen/ApiModel.scala:32`, Page,
  Revision, User, GlobalUser, Log) is what `id-params.tsv` names, and the open pull request #73
  (typed dump tables, 2 of 4) maps `page.page_id`, `revision.rev_id`, `user.user_id` and
  `logging.log_id` to the same kinds for the dump tables (`table-columns.tsv`, `TableRenderer`).
- The response oracle's schemas (`oracle/SchemaRenderer.scala:17-29, 109`) record each key path's
  observed JSON types (`integer`, `string`, …) and the version scan's shapes
  (`codegen/.../codegen/ScanShapes.scala:632-648`) mark those types (`t:`) and a key that held 0 or
  `""` (`0`). Neither knows a Scala type. `apidocs` describes requests only (`ParamDoc.idType` came
  with step 2b); it reads no binding.

### What the bindings read

- 47 binding files (38 in `core`, 2 in `ext-wikibase`, 7 in `ext-wikimedia`); 23 of them define
  selections: about 180 `required`/`optional`/`optionalId` fields, 53 flags and 18 computed fields.
- 51 selection fields read an id or a namespace: `PageId` 13, `RevisionId` 15 (one through
  `BindingSupport.optionalBy`, `AbuseLog.revid`), `UserId` 8, `LogId` 2, `GlobalUserId` 1,
  `Namespace` 12. Their keys: `pageid`, `fromid`, `toid`, `talkid`, `logpage`; `revid`, `parentid`,
  `lastrevid`, `old_revid`, `fromrevid`, `torevid`, `prev`, `next`; `userid`, `fromuserid`,
  `touserid`; `logid`; `id` (GlobalUserInfo); `ns`, `fromns`, `tons`.
- About 25 more id reads sit outside selections, in hand-written decoders and upickle models:
  `Edit` (`pageid`, `oldrevid`, `newrevid`), `Delete` (`logid`), `Purge` (`ns`, `pageid`, `revid`),
  `Users` (`userid` of a missing id), `session.UserInfo` (`id`), `AllRevisions` and
  `AllDeletedRevisions` (the page container's `pageid`, `ns`), `SiteInfo` (a namespace's `id`),
  `query.PageResult` (`ns`, `pageid`), `Block` (`userID`), `RevisionDelete` (`id`, by kind),
  `GlobalUserInfo` (a merged account's `id`, a `UserId`), `WbSearchEntities` (`pageid`), and the
  models `Backlink`, `PageEntry`, `CategoryMember`, `EmbeddedInPage`, `PageLink`, `ParsedLink`.
- **Nothing is mistyped today.** Every key above reads into the id it holds. The id-like keys still
  read as `Long` are exactly the kinds the opaque-ids design leaves out: `rcid`
  (`modules/RecentChanges.scala:61`), the AbuseFilter log's `id` (`wikimedia/AbuseLog.scala:46`),
  the block id (`blockid`, `modules/Users.scala:178`; `id`, `modules/Block.scala:29`).
- A key's name is not enough to know its kind. `id` is a global account (GlobalUserInfo's top
  level), a local user (its `merged[]`), an AbuseFilter log entry, a block, or a namespace
  (siteinfo); `prev` and `next` (compare) are revisions; `logpage` and `talkid` are pages. A table
  of response keys must be keyed by module and key path, not by key alone.

### MediaWiki's abstract schema

- `sql/tables.json` on master
  (https://gerrit.wikimedia.org/r/plugins/gitiles/mediawiki/core/+/refs/heads/master/sql/tables.json)
  has 66 tables and 400 columns: 118 `integer`, 55 `bigint`, 10 `smallint`, 29 `mwtinyint`, 93
  `binary`, 34 `mwtimestamp`, 33 `blob`, the rest few. 79 columns may be null.
- It declares no foreign keys: a table has only `name`, `comment`, `columns`, `indexes`, `pk` and
  `table_options`. 47 column comments say "Key to", "Foreign key to" or "reference to"; about 35 of
  them name an id column (`rev_parent_id`: "Key to revision.rev_id"; `rc_cur_id`: "Key to
  page_id"). 119 integer columns have id-like names; the rest of their kinds are known only by the
  name, and the name misleads at times (`rc_this_oldid` and `rc_last_oldid` are revisions,
  `rc_cur_id` a page). Users are reached through `actor` (`rev_actor` to `actor.actor_user`).
- Nullability does not decide the API's `Option`. `rev_parent_id` and `actor.actor_user` may be
  null, yet the API casts them to an integer and sends 0; `rc_cur_id`, `rc_last_oldid` and
  `rc_logid` are `NOT NULL DEFAULT 0`, and 0 means none. Both read as `optionalId` in the library,
  which no schema fact tells apart from a plain id.
- The tie from a response key to a column lives in each module's PHP, in several forms
  (master, `includes/Api/`):
  - a column read directly: `ApiQueryRecentChanges.php` writes `revid` from `rc_this_oldid`,
    `old_revid` from `rc_last_oldid` (lines 450-451), `rcid` from `rc_id` (457) and `logid` from
    `rc_logid` (529)
    (https://gerrit.wikimedia.org/r/plugins/gitiles/mediawiki/core/+/refs/heads/master/includes/Api/ApiQueryRecentChanges.php);
  - a joined column: `ApiQueryLogEvents.php` writes `pageid` from the current `page_id` and
    `logpage` from `log_page` (351-352), `userid` from `actor_user` (379), and `revid` from the log
    entry's associated revision, no column of `logging` (353-355)
    (https://gerrit.wikimedia.org/r/plugins/gitiles/mediawiki/core/+/refs/heads/master/includes/Api/ApiQueryLogEvents.php);
  - a domain object: `ApiQueryRevisionsBase.php` writes `revid`, `parentid` and `userid` from a
    `RevisionRecord` and its user (356, 358, 385), which serves `revision` and `archive` alike, so
    one key ties to `rev_parent_id` or `ar_parent_id`
    (https://gerrit.wikimedia.org/r/plugins/gitiles/mediawiki/core/+/refs/heads/master/includes/Api/ApiQueryRevisionsBase.php);
  - a serialiser: master's recent changes build the page and user parts through
    `VocabTerm::user(…)->withOptionsFor(VocabDialect::ActionLegacy, …)` (about lines 436-470), so
    the key is no literal of the module at all;
  - a computation: `ApiQueryInfo.php`'s `talkid` comes from a title lookup (414), `lastrevid` from
    `page_latest` (342)
    (https://gerrit.wikimedia.org/r/plugins/gitiles/mediawiki/core/+/refs/heads/master/includes/Api/ApiQueryInfo.php).
  Reading this out of the PHP mechanically is not realistic; the tie would be a hand-kept table.
- Pull request #73 already records the schemas unedited (`snapshots/tables/schemas/`) and keeps
  `codegen/src/main/resources/table-columns.tsv`, whose "id it holds" column says, for the published
  tables' columns, which column an id refers to (17 to `page.page_id`, 6 to `user.user_id`, 4 to
  `revision.rev_id`, 1 to `logging.log_id`, …). The column-to-kind half of the owner's idea is
  being built there, for the dumps.

## Approaches

**(a) A test over every binding's fields against a table of response keys.** `Fields.Spec` gains
the field's value kind (an `IdKind` name, `Namespace`, or none), taken from an evidence at
`Define.apply` with a low-priority default, as `IdNumber` is given today; no macro, one more field
per spec. A table `codegen/src/main/resources/id-keys.tsv`, in `id-params.tsv`'s format
(`{module path or *}`, `{key path}`, `{type}`), lists the keys that hold ids; a shared test
behaviour (beside `BindingStyle`, run by `core` and both packs, reading the table from the test
classpath that already holds `codegen/src/main/resources`) walks every binding object's public
selections by reflection and fails on an id field whose key the table gives another kind or none,
on a key of the table read as a plain number, and on a line nothing uses; the kinds left out
(`rcid`, block, AbuseFilter ids) are a short table with reasons, as `NameFilesSpec`'s `LeftOut` is.
Cost: a small change to `Fields`, a table of about 30 lines, one spec. Catches: every selection
field, offline, in `sbt test`. Misses: computed fields (no key), the ~25 hand-written reads and the
upickle models.

**(b) Types in the oracle's schemas and the scan's shapes.** Once a `Spec` carries its kind, the
schema can add `x-scala-type` per key path, and the shapes a column. On its own that only shows the
type; the check it enables is new: a plain id field (`required[PageId]`) whose key the server sent
as 0 in some row is a missed `optionalId`, a finding the oracle cannot make today. Cost: small after
(a). Catches what (a) cannot (the 0-for-none mistakes) but only for core read bindings and only
where the catalogue seeds the state, and only locally: the oracle is a `Container` spec, never run
by CI.

**(c) `apidocs` describing the response side.** `apidocs` depends on `core` and could describe each
binding's selections (label, key, gate, kind, `Option`) by the same reflection, and `mwx` show
them. That is a feature for callers, not a check; it needs (a)'s kind on the `Spec` and a decision
on what of the response side the library promises (docs/compatibility.md). Cost: medium. Catches
nothing by itself.

**(d) The abstract schema.** A second hand table ties a response key path to a column
(`query+revisions`, `parentid`, `revision.rev_parent_id`), and the kind follows from #73's
`table-columns.tsv`. Beyond (a) it gives: one source of truth for "this is a page id" across
request, response and dumps (a check that the key's kind agrees with the column's); the column's
comment as documentation; and a place to say which `record` field comes from which column, so that
the API's `toRecord` and a future database or dump reader agree (`RevisionRecord.parentId` is
`rev_parent_id` from both). It cannot give `Option` (the PHP casts null to 0, and 0 in a
`NOT NULL DEFAULT 0` column means none), keys that come from no column (`talkid`, a log entry's
`revid`, computed fields), nor the extensions' keys unless their schemas are recorded too
(CentralAuth's is not). Cost: a second table of the same size as (a)'s with a harder column to fill
(the PHP must be read for each line), and it waits for #73.

**(e) A source rule.** A scalafix rule could match `required[RevisionId]("revid", …)`,
`requiredKey[LogId](…, "logid")`, `PageId(page("pageid")…)` and `@key("pageid") pageId: PageId`
against the table, covering the hand-written reads too. It depends on the shapes of the code, which
vary; a later option if (a)'s gap matters.

## Recommendation

Build (a) first, and only (a):

1. `Fields.Spec` records the value kind of a field (an id kind, `Namespace`, or none), from an
   evidence summoned where the spec is built: at `Define.apply`, and at `BindingSupport.optionalBy`,
   which builds its spec directly (`AbuseLog.revid` is a `RevisionId` read so); `IdNumber` may
   become that evidence. A field built some other way is either given the evidence too or listed
   as outside the check, never silently left out.
2. `id-keys.tsv` beside `id-params.tsv`, read by the codegen's name-file loader so that its format
   errors fail the same way, and by the shared spec; key paths so that `id` and `merged[].id` can
   differ. A nested key read by a model's own reader inside one selection (`GlobalUserInfo.merged`
   reads `merged`, and its `FieldReader[MergedAccount]` the nested `id`) is not visible to the spec's
   reflection: such paths stay out of the completeness check, in a table of their own with the
   reader that holds them, until nested readers can report their keys. A sibling file rather than lines in `id-params.tsv`: the two name different things (a
   parameter's unprefixed name, a key path of an answer) and few names are shared.
3. The shared spec in both directions, with a `LeftOut` table matching `NameFilesSpec`'s kinds.
4. A sentence in CLAUDE.md's "Adding a New API Action": an id read outside a selection goes through
   `Fields` or `BindingSupport.requiredKey[Id]`, never a bare `.num.toLong`.

Leave out for now: the oracle's and the scan's types (b), until a 0-for-none mistake is seen; the
response side in `apidocs` (c); the schema tie (d), until #73 has landed and a database reader or a
`record` mapping needs it; the source rule (e).

## Known limits

- Computed fields, the hand-written decoders and the upickle models are outside (a); today they are
  correct by review, and they are a third of the id reads.
- (a) checks the kind against a table someone wrote; a wrong line is as wrong as a wrong binding.
  Its value is that a new id field must agree with a line, and a new line with a field.
- No check of any kind settles `Option`: whether the server omits a key, sends 0 or hides it is the
  API code's, and stays a reading of the PHP with the reason in the scaladoc.
- The opaque types cost nothing at run time, which is why no run-time check can tell them apart.

## Decisions (owner, 2026-12-24)

- Two tables: `id-keys.tsv` beside `id-params.tsv`.
- The hand-written id reads are left to review, with the sentence in CLAUDE.md.
- The schema tie waits for a `record` mapping, once a database or dump reader produces records,
  and builds on #73's `table-columns.tsv`.
- `apidocs` does not describe the response side for now.
- The kinds are one vocabulary, defined once and named by both tables, so the follow-ups below
  need no third table.

## Follow-ups: from a response to the next request

The owner asked about describing which response keys can feed which request parameters, for
linking and for a pipeline whose next request is built from the previous answer.

- In typed code the types already make the link: a field and a setter of one opaque type join, and
  the compiler refuses the wrong id (`wiki.query.revIds(rows.flatMap(_.parentid))`, where
  `parentid` is an `Option[RevisionId]`, compiles; `rows.map(_.userid)` there does not). The second
  stage's batching exists (`revIds` splits by the multi-value limit and continues).
- With one vocabulary of kinds, the mapping is the join of the two tables: every key of a kind
  feeds every parameter of that kind, on the same wiki. The local ids (`PageId`, `RevisionId`,
  `UserId`, `LogId`) name things of one wiki, so a link keeps the wiki the value came from: a
  merged account's `UserId` in `GlobalUserInfo` belongs to the wiki of its row, and sent to another
  wiki it may name a different account. `GlobalUserId` is the one kind that holds across a farm. `apidocs` or `mwx` could show it ("`parentid` feeds
  `revids`, `fromrev`, `torev`"), and `mwx` could chain answers without types.
- Beyond the ids: most chaining goes through strings (a title to `titles`, a user to `ucuser`,
  a timestamp to `rvstart`, file names, tags), which would need kinds of their own and so more
  opaque types; a parameter whose meaning depends on another (`revisiondelete`'s `ids` by `type`)
  needs a condition, not a kind alone.
- MediaWiki chains on the server through generators, one round trip and one continuation per
  batch; a pipeline would pick a generator where one exists and run a client stage only where
  none does. A pipeline API (a stage starting while the previous one pages, a resume token across
  stages, per-stage errors and limits) is a design of its own.


## Follow-ups: which wiki a value belongs to (owner, 2026-12-24)

Today an id or a title holds no wiki: values stay on theirs by structure (the oversight bot's plan
and writer per wiki, a merged account's `wiki` beside its `localId`, the popular bot's one wiki),
and the one check is `mwx`'s resume token, which records the endpoint and the account.

- **No compile-time scope.** Ids typed by their `Wiki` (path-dependent types) would name the wrong
  thing: a `Wiki` is a connection, and one wiki has several (`Sites.open`'s writers, a resume token
  taken up by a fresh `Wiki`); the wiki is known only at run time (`--wiki`); and `model` and
  `record` are read from dumps and files, where there is no `Wiki`.
- **A run-time tag where values cross wikis:** `OnWiki[A](site: SiteId, value: A)`, the site being
  the wiki's database name from siteinfo (`ukwiki`). A call that takes one compares its site with
  the wiki it is sent to and fails with a typed error when they differ; single-wiki code keeps
  plain values. Designed with the pipeline API and `mwx`'s chaining, where values flow from one
  request into the next without a person looking, and used by bots that work across wikis.
- **Answers that hold another wiki's values carry that wiki:** `MergedAccount` does; a language
  link is `lang` with `title`; a new binding of such an answer follows the same rule.
- **The query engine's resume token names its wiki:** beside `mediawiki4s-batch` a reserved key
  holds the wiki's database name, checked on resume, so a token taken up by another connection to
  the same wiki resumes and one taken to another wiki fails instead of continuing the wrong list.
  A small fix of its own.
- **Kinds that are not per wiki:** `GlobalUserId` (a farm), Wikidata's entity ids (the
  repository), a Commons file seen from another wiki (the engine's `Known` page); they need no tag,
  or only their farm or repository.

## Calls for the owner

- One table or two: `id-keys.tsv` beside `id-params.tsv` (recommended), or a side column in one
  file.
- Whether the hand-written reads should be covered now (a source rule, or moving them onto
  `Fields`), or left to review with the CLAUDE.md sentence.
- Whether the schema tie is wanted for response keys at all, or only for `record` fields once a
  database reader exists, and whether it waits for #73's `table-columns.tsv`.
- Whether `apidocs` should describe the response side (a promise to callers, docs/compatibility.md).
