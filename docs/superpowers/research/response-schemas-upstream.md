# Response schemas upstream: what MediaWiki describes, and what it means for us

Research of 2026-12-18. The question: do MediaWiki and Wikimedia describe the Action API's
response formats in machine-readable form? What has been done, what is planned, and how it relates
to the response oracle and the version scan.

**What was verified, and what was inferred.** The following were read directly: a shallow clone of
mediawiki/core (master at 1.48.0-alpha, and REL1_43 to REL1_47; there is no REL1_48), seven
Phabricator tasks (T432696, T432694, T432697, T440117, T203025, T420988, T432799), the OpenAPI spec
that test.wikipedia.org serves for `content/v2-beta`, and the HISTORY file. Statements marked
*(inferred)* rest on reasoning from the PHP, or on a search-result summary, without a page or file
read to confirm them. No output of our oracle was read: section 6 reasons from the binding and the
PHP.

## Summary

- MediaWiki has started to describe Action API responses in JSON Schema, from **1.47**. This is part
  of the API Platform team's "Action API Modernization" epic (T432694, open). It is not a schema of
  api.php itself. An action module that implements `ApiRestHybrid` returns a helper. The helper
  names a schema of the module's answer **as a REST route serves it**. `GenericActionHandler`,
  `GenericListHandler` and `GenericItemHandler` then put that schema into the module's OpenAPI spec
  under `/w/rest.php/specs/v0/module/...`.
- There are seven such files in master (`includes/Api/Schema/`) and three in REL1_47. They cover
  `move`, `list=backlinks`, `list=categorymembers`, `list=logevents`, `list=recentchanges` and
  `list=allcategories`, plus the list envelope. REL1_43 to REL1_46 have none: they have only the
  schemas of the hand-written REST handlers (`includes/Rest/Handler/Schema/`).
- For `move`, the schema is the action module's own `move` object, at formatversion 2 with `Strip`
  set to `all`. For lists, the schema describes REST items inside a `{items, pagination}` envelope.
  In 1.47 these items use the action keys (`pageid`, `ns`, `title`). In master (1.48) they use the
  new "shared vocabulary" (T440117, in progress), in which a page is a nested object
  `page: {namespace, title}`. api.php keeps its old keys through a dialect table, `ActionLegacy`.
- Optionality is shown by leaving a key out of `required`. A prop gate is written as prose
  ("Only present if requested with the ids prop"). Flags are described as "Present, and true, if
  …". The vocabulary fragment states "No field is nullable: fields that do not apply are omitted".
  The schemas do not mark omissions that depend on visibility. They never set
  `additionalProperties: false`.
- Earlier attempts: `action=paraminfo` reported result properties from 1.20. These were deprecated
  in 1.24 (2014) and removed in 1.27. T203025 ("Document return values for action=edit API",
  open, low priority) is the documentation request, and it has been dormant since 2022.
- Recommendation: record upstream schema presence per version in the version scan now. Cross-check
  later. Change nothing in our own format beyond what is noted in section 7.

## 1. Tasks, epics and discussions

| Task | What | Status, latest activity | Owner (team or tag) |
|---|---|---|---|
| T432694 | Epic: Action API Modernization (PP3.5 26/27). Exposes RPC-style actions as versioned REST routes described with OpenAPI, list modules as paginated REST endpoints, and prop and generator modules through GraphQL later. | Open, 2026-12-15 | MediaWiki-API-Platform-Team; OKR-Work |
| T432696 | Experiment: expose an RPC action API endpoint in a REST-framework module. One goal was "an OpenAPI spec … including a response body schema". | Resolved 2026-09-25, last activity 2026-11-03 | MediaWiki-API-Platform-Team; MW-1.47-notes |
| T432697 | Experiment: expose a list query module (backlinks) as a REST endpoint with pagination and a response schema. | Resolved 2026-10-14, last activity 2026-11-17 | MediaWiki-API-Platform-Team; MW-1.48-notes |
| T440117 | vNext: shared vocabulary for API responses (page, revision, user, expiry) across the Action and REST APIs. Its schema fragments are to go on schema.wikimedia.org. | In progress, 2026-12-17 | MediaWiki-API-Platform-Team; MediaWiki-REST-API; MW-1.48-notes |
| T441314 | vNext: pagination envelope support. | Open | (subtask of T432694) |
| T432703 | Generic mechanism for exposing RPC-style ApiModules through REST. | Open | (subtask of T432694) |
| T436749, T436750 | Which global parameters to forward; where warnings go when a module is exposed through REST. | Open | (subtasks) |
| T441103 | REST adapter for a single item of a list. | Resolved | (subtask) |
| T432799, T438207 to T438209 | Shared REST schema repository (`api-platform-schemas`), deployed under schema.wikimedia.org; JSON Schemas of the error bodies, which are validated. | Resolved (2026-09-15 for T432799) | MediaWiki-API-Platform-Team; Data-Engineering |
| T203025 | Document the return values of `action=edit`. It records that the API once had a response-format specification, removed in 2014 because it was undocumented, inconsistent and stale. It doubts any such description can be maintained. | Open, low priority; last change 2024-12-26 | Documentation; MediaWiki-Action-API; MediaWiki-Page-editing |
| T420988 | Examples of request parameters in REST OpenAPI descriptions (parent epic T422480). Response examples are T427361. | Resolved 2026-05-19 | MediaWiki-REST-API; MediaWiki-API-Platform-Team; REST only |

The earlier attempt mentioned in T203025 is confirmed by core's HISTORY file. "The paraminfo module
now also contains result properties for most modules" is a 1.20 note. The `APIGetResultProperties`
hook "no longer used" and the deprecation of `ApiBase::getResultProperties` and
`getFinalResultProperties` are 1.24 notes. The removal of both is a 1.27 note.

No RFC or mailing-list thread about describing api.php's own answers turned up. *(inferred: search
only; wikitech-l was not searched.)*

## 2. What exists in code

The REST framework has had `Handler::getResponseBodySchema()` since 1.42 and
`getResponseBodySchemaFileName()` since 1.43. `Handler::generateResponseSpec()` puts the schema
into the route's OpenAPI `200` response.

**Schema files by branch:**

| Branch (version) | `includes/Api/Schema/` (action modules) | `includes/Rest/Handler/Schema/` (REST handlers) | Other |
|---|---|---|---|
| REL1_43 (1.43.14) | none | ExistingPageBare, ExistingPageHtml, ExistingPageSource, MediaFile, MediaLinks, NewPage, PageHistory, PageLanguageLinks, RevisionMetaData, SearchResults | |
| REL1_44 (1.44.6) | none | REL1_43's files without RevisionMetaData, plus ExistingRevisionHtml, ModuleSpec, PageHistoryCount, RevisionCompare, RevisionMetaDataBare, RevisionMetaDataWithSource | |
| REL1_45 (1.45.9), REL1_46 (1.46.5) | none | as REL1_44, plus ContentLintErrors | |
| REL1_47 (1.47.1) | Backlinks-item, List-response, Move-response | ExistingPageV2 and ExistingRevisionV2 replace the Bare, Html and RevisionMetaData variants; MediaFileThumbnails added | `includes/Rest/schemas/pagination-v1-beta.json`; test schema `GenericActionHandlerTest.schema.json` |
| master (1.48.0-alpha) | Backlinks-item, Category-item, CategoryMember-item, List-response, LogEvent-item, Move-response, RecentChange-item | as REL1_47 | `includes/Rest/schemas/vocabulary-v1-beta.json`, `pagination-v1-beta.json` |

**Which module uses which file (master):**

- `ApiMove::initRestMode` names `Move-response.json`. Its routes are `POST /content/v2-beta/pages:move`
  and `/pages:move/{from}`, in `includes/Rest/content.v2-beta.json`.
- `ApiQueryBacklinks` names `Backlinks-item.json`. Its route is
  `GET /content/v2-beta/pages/{title}/backlinks`.
- `ApiQueryCategoryMembers` names `CategoryMember-item.json`. Its route is
  `GET /navigation/v2-beta/categories/{name}/members`.
- `ApiQueryAllCategories` names `Category-item.json`. Its routes are `GET /navigation/v2-beta/categories`
  and `/categories/{name}`.
- `ApiQueryLogEvents` names `LogEvent-item.json`. Its routes are `GET /patrolling/v2-beta/logevents`
  and `/logevents/{id}`.
- `ApiQueryRecentChanges` names `RecentChange-item.json`. Its route is
  `GET /patrolling/v2-beta/recentchanges`.
- `ApiListRestHelper` wraps each item schema in `List-response.json`, an `allOf` of the pagination
  fragment and `{items: [...]}`.

In master the three `v2-beta` module files are in `ModuleManager::CORE_ROUTE_FILES`, so they are on
by default. In REL1_47 no route file uses an adapter: only test route files do. The helper classes
and the three schema files therefore ship in 1.47 unused. The classes are marked
`@unstable since 1.47`.

`EditHandler` (`PUT /v1/page/{title}`, `POST /v1/page`; present in REL1_43 and master) wraps `action=edit`
through `ActionModuleBasedHandler`. It rebuilds a page object from the revision it loads
(`ExistingPageSource.json`, `NewPage.json`). That schema does not describe `action=edit`'s answer.

**Do the schemas describe an Action API module's own answer?**

- `move`: almost. `ActionModuleBasedHandler::execute` runs the module with `formatversion=2` and
  `errorformat=plaintext`. It reads the result with `Strip => all, Dialect => false`, and
  `GenericActionHandler::mapActionModuleResult` returns `$data['move']`. The REST body is
  therefore the `move` object of api.php's fv2 answer, and `Move-response.json` describes it. The
  one gap is that it leaves out `talkmove-errors`, which `ApiMove` writes when the talk page move
  fails. Without `additionalProperties: false` the key is allowed but not described.
- Lists in 1.47: the item schema (`Backlinks-item.json`, with `pageid`, `ns`, `title`, `redirect`
  and `redirlinks`) is the fv2 row of `list=backlinks`. The envelope is REST:
  `items` and `pagination.next.params` stand in for `query.backlinks` and `continue`.
- Lists in master: the items are rendered in the `rest26` dialect (`vocabularyDialect` in the
  module file). Since 1.48 a module puts `VocabTerm` values in its result
  (`ApiQueryBase::addTitleInfo` and `ApiQueryRecentChanges`). `ApiResult` renders them for api.php
  in the `ActionLegacy` dialect: a page spreads to `ns` and `title` (and `pageid`, 0 if missing),
  and a user to `user` and `userid` with the `anon` and `temp` flags. The REST response factory
  renders them as nested `page`, `user` and similar objects. The item schemas in master describe
  the REST rendering, so `page: {namespace, title}` stands where api.php sends `ns` and `title`.
  api.php's output is meant to stay the same: T440117 lists merged changes that "pin output for
  modules that add pages and users".
- test.wikipedia.org's live `content/v2-beta` spec still has the 1.47 shape for backlinks (`ns`,
  `title`), and its move schema is the one above. The deployed version is between REL1_47 and
  master. The shape is beta and has already changed once.

Upstream checks the schemas against real responses. Core's `tests/api-testing/REST/*.v2-beta/*.js`
(Backlinks, Move, Categories, LogEvents, RecentChanges) assert `expect(res).to.satisfyApiSpec`
with `chai-openapi-response-validator`. The PHPUnit tests check that the item schema is injected
(`ApiQueryBacklinksTest`) and that module specs match the mwapi meta-schema (`RestStructureTest`).

## 3. What T432696 concluded, and what followed

T432696 was closed as resolved after four core changes merged in September 2026:

- `BinaryBooleanDef`;
- module init and typedef overrides for reuse by the framework;
- registering action modules through module files (`adapter: {type: action}`);
- `move` exposed as a `v2-beta` endpoint.

Its comments record no conclusion beyond the merges. Its stated goal was a generated OpenAPI spec
with a response body schema, and `Move-response.json` met it. The schema is hand-written and named
by the module's REST helper, not derived from the PHP.

What followed:

- T432697 did the same for a list module: the `list` adapter (change 1327095) and "Describe
  list=backlinks REST responses" (change 1352135). It also raised the problem that a shared page
  object makes the `title` and `ids` prop values meaningless.
- T441103 added the single-item adapter.
- T440117 is building the shared vocabulary, with dialects in core since 1.48 and its fragment
  schemas staged in `includes/Rest/schemas/` until schema.wikimedia.org serves them.
- Open follow-ups: T432703 (a generic mechanism), T436749 (global parameters), T436750 (warnings),
  T441314 (pagination envelope) and T436748 (a user-account module). Generators and prop modules
  are left to a GraphQL experiment, T432701, which is open.

## 4. Wikimedia's published specs

- The `/w/rest.php/specs/v0/module/{module}/{version}` specs (`ModuleSpecHandler`, Special:RestSandbox)
  include response schemas wherever a handler or an action helper names one. One
  documentation page was fetched: test.wikipedia.org's `content/v2-beta` spec. It has JSON schemas
  for the `200` answers of `GET /pages/{title}`, `/revisions/{id}`, both move routes and backlinks,
  `text/html` string schemas for the HTML routes, and a reference to an external generic error
  schema for every route.
- The schemas there are REST bodies. No Wikimedia spec describes api.php responses, and api.php
  itself publishes none: `paraminfo` and `help` describe requests only.
- The older RESTBase `/api/rest_v1/` docs now redirect to Special:RestSandbox, according to the
  Wikimedia APIs changelog of January 2026 *(inferred: search summary, page not read)*.

## 5. Optional versus always present

- `required` lists the keys that are always present. In the action schemas these are `move`'s
  `from`, `to`, `reason`, `redirectcreated` and `moveoverredirect`, the backlinks item's `pageid`
  and `page` (or `ns` and `title` in 1.47), and a vocabulary `PageReference`'s `namespace` and
  `title`. The item schemas of the prop-driven lists (categorymembers, logevents, recentchanges)
  have **no** `required` at all.
- Prop gates are prose only: "Only present if requested with the ids prop". There is no
  machine-readable equivalent of our `x-gate`.
- Flags that are true only: "Present, and true, if …". These match our `flag`.
- Values that stand for none are prose too: "0 if there is none" (`pageid`, `logpage`,
  `old_revid`), and "0 for an anonymous user" (`userid`). These match our `x-none` and `optionalId`.
- Nullability: the REST handler schemas use OpenAPI 3.0 `nullable: true` (`PageHistory`,
  `MediaFile`, `latest.timestamp`). The vocabulary fragment rules it out ("fields that do not apply
  are omitted"), and so do event schemas (T440117).
- Not covered: omissions that depend on what the reader may see. For example, `pageid`, `page` and
  `params` of a log entry whose action is hidden are absent for a reader without the right, and so
  is `user` behind `userhidden`. The schemas also cover only one dialect and say nothing about
  which version introduced a key.

For our rule (whether a field is `Option` is decided from the PHP), the upstream schemas are
hand-written claims of the same kind as our scaladoc reasons. They are not evidence: CI tests them
against a few seeded responses, as our oracle does.

## 6. Comparison: `edit`, `move` and `logevents`

**edit.** No schema of `action=edit`'s answer exists on either branch. The REST `PUT /v1/page/{title}`
answer is a page object rebuilt from the saved revision (`ExistingPageSource.json`). Our oracle
does not observe writes either (its design leaves the nine typed writes out). There is nothing to
compare.

**move.** This is the only action whose own answer has an upstream schema (`Move-response.json`,
1.47 and master). It agrees with `ApiMove::execute`, which writes the same keys in REL1_43 and
master. It also agrees with our `Move` binding: `from` and `to` required; the
`redirectcreated` and `moveoverredirect` booleans; the `talkfrom`, `talkto` and
`talkmoveoverredirect` triple when the talk page moved; and `subpages` and `subpages-talk` as an
array of `{from, to | errors}` or an object `{errors}`. The schema lacks `talkmove-errors`, which our
binding reads (`TalkMove.Failed`). Its `required` also keeps `reason`, which our binding does not
read. Our oracle has no observation of `move` to set beside it, because writes are out of its
scope.

**logevents.** Our oracle covers this module and master has a schema for it (`LogEvent-item.json`).
REL1_43's PHP (`ApiQueryLogEvents::extractRowInfo`) gives the keys an oracle run on 1.43 would see.
*(inferred: no oracle output read)*

| Key (api.php, 1.43) | Our binding | What the oracle would record | Master's REST schema |
|---|---|---|---|
| `logid` | `required`, gate `ids` | required within its gate; `x-gate: [ids]` | optional, prose "if requested with the ids prop" |
| `ns`, `title` | `optional`, gate `title` | gate `title`; `x-absent-in` for a reader denied the hidden action | a `page: {namespace, title}` object instead (rest26) |
| `pageid`, `logpage` | `optionalId`, gate `ids` | `x-none` 0; absent where the action is hidden | integers, prose "0 if there is none" |
| `revid` | `optional`, gate `ids` | absent when the entry has no revision | prose "if there is one" |
| `params` | `optional`, gate `details` | absent where the action is hidden, or `log_params` is empty | untyped, prose gate |
| `user`, `userid`, `anon`, `temp` | `optional`, `optionalId` and flags | absent behind `userhidden`; `temp` accepted as not seeded | `user` string, `userid` integer, flags (master's logevents still writes `user` flat) |
| `tags` | `required`, gate `tags` | required within its gate | optional, prose gate |
| `actionhidden`, `userhidden`, `commenthidden`, `suppressed` | flags | flags | "Present, and true, if …" |

There are three differences of kind:

- the oracle's `x-gate` is machine-readable, where upstream's gate is prose;
- the oracle records omissions by visibility per reader (`x-absent-in`), which upstream does not
  describe;
- upstream describes a different rendering (rest26) and envelope.

Key for key, the two agree wherever both say anything.

## 7. How this could serve us

**A. Record upstream schema presence per version in the version scan.** For each version, record
which action modules implement `ApiRestHybrid`, which schema files `includes/Api/Schema/` holds,
and the module files' `vocabularyDialect`. These could be read from the source tree at the version's
tag, or from the container's `/w/rest.php/specs/v0/module/...` (1.47 and later). Cost: small; it is
one more column, and for 1.27 to 1.46 the answer is "none". Value: the scan shows from which release
upstream has a description, and when the shape changed (1.47 action keys, 1.48 rest26).

**B. Cross-check the oracle's schemas against upstream's for the modules both cover.** These are
`backlinks`, `categorymembers`, `logevents` and `recentchanges` (`allcategories` and `move` are not
in the oracle). This needs:

- a translation through the `ActionLegacy` table (`page` → `ns` and `title`; `user` → `user`,
  `userid`, `anon` and `temp`);
- the envelope removed;
- prose gates parsed or ignored;
- an oracle run on a 1.47 or 1.48 container, since the 1.43 oracle has no upstream counterpart.

Cost: moderate, and recurring while upstream is beta (the shape changed between 1.47 and 1.48).
Value: limited. The two disagree mostly where upstream is silent (visibility), and neither side's
claim settles `Option` versus plain, which still comes from the PHP. This is worth doing only after
the oracle's schemas are committed (`snapshots/core/responses/`) and the scan has containers of
1.47 and later.

**C. Contribute upstream.** Options:

- *(a)* report gaps the oracle finds, such as `move`'s `talkmove-errors` and omissions under
  `actionhidden` or `userhidden`, on T440117 or T432694;
- *(b)* propose a machine-readable gate annotation (an `x-` key with the prop values that bring a
  key), since T432697 already found that props and the shared page object clash;
- *(c)* offer schemas for fv2 api.php answers.

Cost: (a) and (b) are low, one comment each, but outward-facing, so they need the owner's
decision. (c) is high and unlikely to land: upstream's direction is REST routes in the rest26
dialect, and T203025 records doubt that action-side descriptions can be maintained.

**D. Generate or check bindings from upstream schemas.** Not recommended. The schemas are
hand-written, REST-shaped, beta, and cover six modules.

**What to adopt in our own format, cheaply:**

- keep "omitted, never null", which matches the vocabulary fragment and event schemas;
- keep `x-gate` and `x-none` as they are, since upstream has no machine-readable form to align
  with;
- if the schemas go into `docs.json` (the "response shapes in the docs" idea), add the gate's prose
  in upstream's wording, "Only present if requested with the {prop} prop".

**Recommendation.** Do A as part of the version scan now. Defer B until the oracle's schemas are
committed and a container of 1.47 or later is in the scan. Raise C(a) and C(b) with the owner as
one Phabricator comment on T440117, which is in progress and so the place where a gate annotation
could still be shaped; do not do C(c) or D. Watch T440117 and T441314: when the vocabulary and the
envelope leave beta, B becomes cheaper and more worthwhile.

## Sources

Phabricator:
- https://phabricator.wikimedia.org/T432694 (Action API Modernization epic)
- https://phabricator.wikimedia.org/T432696 (RPC action endpoint experiment)
- https://phabricator.wikimedia.org/T432697 (list module endpoint experiment)
- https://phabricator.wikimedia.org/T440117 (shared vocabulary)
- https://phabricator.wikimedia.org/T432799 (shared REST schema repository)
- https://phabricator.wikimedia.org/T203025 (document action=edit return values)
- https://phabricator.wikimedia.org/T420988 (examples in OpenAPI descriptions)
- Named but not read: T432703, T436749, T436750, T441103, T441314, T432701, T436748, T438207 to T438209, T427361, T422480

Gerrit changes (from the tasks, not read):
- https://gerrit.wikimedia.org/r/c/mediawiki/core/+/1327095 (REST: adapter for list query modules)
- https://gerrit.wikimedia.org/r/c/mediawiki/core/+/1352135 (API: describe list=backlinks REST responses)
- https://gerrit.wikimedia.org/r/c/mediawiki/core/+/1329601 (REST: generic wrapper for action API modules)

mediawiki/core files (master unless the link names a branch):
- https://github.com/wikimedia/mediawiki/tree/master/includes/Api/Schema
- https://github.com/wikimedia/mediawiki/blob/master/includes/Api/Schema/Move-response.json
- https://github.com/wikimedia/mediawiki/blob/master/includes/Api/Schema/LogEvent-item.json
- https://github.com/wikimedia/mediawiki/blob/master/includes/Api/Schema/Backlinks-item.json
- https://github.com/wikimedia/mediawiki/blob/REL1_47/includes/Api/Schema/Backlinks-item.json
- https://github.com/wikimedia/mediawiki/blob/master/includes/Api/ApiRestHelper.php
- https://github.com/wikimedia/mediawiki/blob/master/includes/Api/ApiListRestHelper.php
- https://github.com/wikimedia/mediawiki/blob/master/includes/Api/ApiRestHybrid.php
- https://github.com/wikimedia/mediawiki/blob/master/includes/Api/Vocab/VocabDialect.php
- https://github.com/wikimedia/mediawiki/blob/master/includes/Rest/Handler/ActionModuleBasedHandler.php
- https://github.com/wikimedia/mediawiki/blob/master/includes/Rest/Handler/EditHandler.php
- https://github.com/wikimedia/mediawiki/blob/master/includes/Rest/Module/ModuleManager.php
- https://github.com/wikimedia/mediawiki/blob/master/includes/Rest/content.v2-beta.json
- https://github.com/wikimedia/mediawiki/blob/master/includes/Rest/navigation.v2-beta.json
- https://github.com/wikimedia/mediawiki/blob/master/includes/Rest/patrolling.v2-beta.json
- https://github.com/wikimedia/mediawiki/blob/master/includes/Rest/schemas/vocabulary-v1-beta.json
- https://github.com/wikimedia/mediawiki/blob/master/includes/Rest/schemas/pagination-v1-beta.json
- https://github.com/wikimedia/mediawiki/tree/REL1_43/includes/Rest/Handler/Schema
- https://github.com/wikimedia/mediawiki/tree/master/tests/api-testing/REST
- https://github.com/wikimedia/mediawiki/blob/master/HISTORY (1.20, 1.24 and 1.27 notes on result properties)

Published specs and documentation:
- https://test.wikipedia.org/w/rest.php/specs/v0/module/content/v2-beta (read once)
- https://www.mediawiki.org/wiki/Wikimedia_APIs/Changelog (search summary only)
