# Response oracle: the typed bindings checked against the server (design, 17 December 2026)

**Status:** design, for approval. It is the first step of deriving response metadata from the
server: this step compares what the container wiki answers with what the hand-written bindings
decode, and generates nothing. Generating bindings from oracle data is a later project that will
reuse this one's observations.

## Intent

A binding's fields are decided by reading MediaWiki's PHP source: which prop value brings a key,
whether the server can omit it, what type it has. Nothing checks those decisions against a server
afterwards, so a wrong gate, a plain field the server can omit or a key a MediaWiki upgrade renamed
is found only when a user's decode fails. The response oracle asks the container wiki how each
typed module really answers, over data it seeds in the states that make the server omit keys, and
compares that with what each binding's decoder does. It stays in the build as a `Container` spec,
so a new binding or an upgraded container is checked by the same run; for now that run is local
(see Where it runs).

The project's rule stands: a recording cannot prove that a key is always sent, so a plain field is
not confirmed by the oracle; it is only contradicted by it. What the oracle can prove is that a key
is omitted, which gates bring it, its JSON type and its nesting.

## Goals

- A `Container` spec that fails when a typed core read binding and the server disagree:
  1. a plain (required) field whose key the server omitted for a seeded state;
  2. a field that treats its key's absence as none (`Option`, flag, `optionalId`, a computed
     field's none) whose key the oracle never saw absent, unless the table of accepted differences
     lists it with the state that makes the server omit it and the PHP reason;
  3. a key the binding reads that the server never sent under the binding's prop values, unless
     listed with the state that makes the server send it;
  4. a gate that does not match: a field sends a prop value that does not bring its key, or a key
     arrives only under prop values the field's gate lacks;
  5. a real (unaltered) response that the binding's decoder fails on;
  6. a key of the module's own answer that no field of the binding reads, unless listed as
     deliberately unread with a reason;
  7. a table entry that no longer applies (the difference is gone, the label or key no longer
     exists);
  8. a typed core read binding that the oracle does not cover.
- A report of everything observed and inferred under `target/`, so a failure can be read in full,
  with the time each phase took, and the observed shapes as one JSON Schema per module.

## Non-goals

- Generating `Fields`, models, fixtures or specs from the observations (the next project).
- The nine typed writes (`block`, `delete`, `edit`, `move`, `protect`, `purge`, `revisiondelete`,
  `undelete`, `upload`): their answers need a write scenario per state and have no prop values to
  compare; a later step.
- The packs (`ext-wikibase`, `ext-wikimedia`): the container runs stock MediaWiki without their
  extensions.
- The request side (parameter names, enumeration values): the snapshot oracle and the apidocs
  explainer cover requests.
- Deciding optionality from observations alone: a field the oracle never saw omitted is not made
  plain by this project.

## Anti-goals

- A check whose verdict depends on what other `Container` specs did before it (see Determinism).
- Trusting declarations: the check observes what a decoder does, never what a binding says it does.
- A difference made to pass by anything but a fixed binding or a table entry with a reason.
- Writing to any wiki but the container's, or committing what the server answered.

## Constraints

- `Container` specs run only with `MEDIAWIKI4S_CONTAINER=1`, against wiki 1 (`ExampleWiki`), through
  `ContainerWiki`, which refuses a non-loopback endpoint and checks the sitename before the first
  login or write. The check needs only wiki 1.
- The container is shared by the other `Container` specs in the same `sbt test` run, in an order
  that is not fixed.
- Tests may use the raw tier (`wiki.request`); the bindings-not-raw-calls rule is for bots.
- `Fields` keeps its field specs in `private val specs`: a field's gate is not readable outside the
  class today.
- Hand-written code follows CONTRIBUTING.md's style and the scalafix test configuration.
- Privacy: seeded content is neutral (`Oracle {run}/…` titles, the container's `Example*`
  accounts); nothing the server answered is committed.

## Approaches

1. **Probe the decoders (chosen by the owner).** Each binding's own decoder runs on the server's
   real answers and on altered copies of them; what breaks or changes shows which keys it reads and
   what it does when one is missing. Checks the behaviour users get, computed fields and renamed
   model keys included, with no new hand-written metadata; the probing logic is the hard part.
2. **Declarations as data.** `Fields.Spec` and the fixed-row models carry each field's key, kind
   and gate, and the check diffs them with the observations. Simple and exact, and the generation
   step will need this metadata, but it checks what bindings declare, not what they do: a wrong key
   list of a computed field, or a reader that behaves otherwise than its type suggests, passes.
3. **Parsing the binding sources** (scalameta). Rejected: fields are built through helpers
   (`BindingSupport`, shared selections), and a parser breaks with the code's shape.

The owner also decided: a permanent check, not a one-off experiment; strict on both an unconfirmed
`Option` and an unread key (each fails unless listed with a reason).

## Design

### Scope

The 27 typed read modules of `core` (those `docs/coverage.md` lists with tier `fixed` or `selected`
that are not writes):

- **Selections (16):** `compare`, `expandtemplates`, `parse`, `query+alldeletedrevisions`,
  `query+allrevisions`, `query+allusers`, `query+categories`, `query+imageinfo`, `query+info`,
  `query+langlinks`, `query+logevents`, `query+recentchanges`, `query+revisions`, `query+search`,
  `query+usercontribs`, `query+users`.
- **Fixed rows (11):** `paraminfo`, `query+allpages`, `query+backlinks`, `query+categoryinfo`,
  `query+categorymembers`, `query+embeddedin`, `query+images`, `query+links`, `query+siteinfo`,
  `query+templates`, `query+userinfo`.

Goal 8 derives the list the same way `Coverage` does (the binding files' tier lines) and fails when
a typed core binding is neither covered nor one of the nine writes named in the spec.

### Seeding: the state catalogue

Before observing, the check creates its own data on wiki 1, through the library's typed writes
(`wiki.pages.save`, `Upload`, `Delete`, `Protect`, `RevisionDelete`, `Block`), as `ExampleAdmin`
(the `suppress` group), with other authors from the container's accounts and anonymous edits
(`anonymousWrites`). Every seeded title starts with `Oracle {run}/`, where `{run}` is unique to the
run, so a reused container does not mix runs. The catalogue is a list in the spec; each entry names
the state, how it is made and which rows it yields. The first catalogue:

- pages: an ordinary page with two revisions, a page in another namespace (talk, file, category),
  a redirect, a protected page, an empty category and a category with members of each kind, a page
  that links, transcludes and has language links. *(My call:)* the stock interwiki list has no
  language-code prefixes, so `[[xx:Title]]` would be an ordinary link; the container's setup adds
  two language prefixes pointing at `example.org` addresses, which also changes `siteinfo`'s
  interwiki map for every spec (the builder confirms that no spec depends on its exact content);
- revisions: an IP address's edit; a revision with its user, comment and text each hidden
  (revision deletion), and one suppressed; a page creation (`parentid` 0);
- deletion: a deleted page (deleted revisions for `alldeletedrevisions`), a file with two versions
  of which the old one is deleted;
- log entries: the entries the actions above write, one with its performer hidden;
- titles without a page: missing, invalid, special and interwiki (for the page-set modules);
- users: an account of the oracle's own that edits, one that is blocked, and one blocked with its
  name hidden; never an account another spec uses (the container's setup gets the oracle's own
  accounts).

A state the container cannot make yet (a temporary account: MediaWiki 1.43's container has them
off, and turning them on would change other specs' anonymous edits) is not seeded; a field it
would confirm goes in the table with that state named.

### Observing

All observing requests are raw (`wiki.request`) so the full answer is kept; decoding happens
afterwards, offline. Per module:

- **Per prop value:** for a selection, a request with each value of its prop parameter alone, one
  with all of them, and a baseline without the module (for a `prop=` module, the same page set
  with no `prop`); for a fixed row, its request as the binding sends it.
- **MediaWiki's examples:** each example of the module in `snapshots/core/help/{path}.json`, with
  its page set or user replaced by the seeded rows. *(My call:)* an example's answer is evidence of
  presence only: a key it shows counts as seen (goal 3), with its type and the prop values that
  brought it (goal 4). It never counts as an omission (goals 1 and 2), as an unread key (goal 6)
  or as a decode failure (goal 5), because an example may send parameters the binding never sends
  (`siprop=dbrepllag`, its own `rvlimit`), which shape the answer otherwise. An example the
  binding's decoder cannot read is listed in the report, not failed.
- **Readers** *(my call)*: every observing request is sent by three readers: anonymous, the
  container's sysop without `suppress` (`ExamplePatroller`), and `ExampleAdmin` in the `suppress`
  group. Hidden and suppressed parts are omitted only for readers without the rights to see them,
  so the omissions the catalogue provokes appear in the first two views. Every goal applies to
  every reader's answers: a plain field whose key an anonymous reader does not get is goal 1,
  because anonymous reads are what most callers make.
- **Over the states:** the page set or the list's filter names the seeded rows of every state at
  once where the module allows it (one request per prop value, not per state); continuation is
  followed to the end.

**Determinism:** only rows the run seeded count: titles under its prefix, its accounts, the
revision, log and file ids it recorded while seeding. Rows other specs created are dropped before
anything is inferred, so a verdict never depends on what ran before.

Per module, the **observations** are: for each key path of a row (`slots.main.content` included),
under which prop values it was present, in which seeded states it was absent, and its JSON types.
The **module's own keys** are those present with the module and absent from the baseline (for a
fixed-row list, every key of its rows).

### Probing

For each claim unit of a binding (a selection's public `Fields` value, such as `Revisions.ids`;
a fixed row's model as a whole) the probe runs the binding's decoder (`PropModule.decode`,
`PagedCall.decodeBatch`, `ApiCall.decode`) on each recorded answer that requested the unit's prop
values, then on altered copies: each key path of the row removed, set to `null`, to `0` and to
`""`, and given a value of another JSON type. Over all samples:

- the unit **reads** a key when some alteration of it changes the result or makes the decode fail;
- it **requires** a key when removing it makes the decode fail;
- it treats a key's **absence as none** when removing it gives `None`, `false` or an empty value;
- it treats **`0` or `""` as none** when that alteration gives none.

A flag that reads `false` without its key is told from an unread key only by a sample where the key
is sent; the catalogue provides one for each flag (goal 3 fails otherwise). A unit's **gate**
is its `Fields` gate: `Fields` exposes its specs to the package (`private val specs` becomes
`private[mediawiki4s] val specs`; nothing public changes), and the check reads each spec's `Gate`.

### Comparison

Goals 1 to 8 are the rules; each finding names the module, the unit's label, the key path, the
state or prop value, the reader, and the sample's request. Goals 1, 4 and 5 cannot be accepted by
the table: the binding is fixed. Goal 4 applies only to a key the oracle has seen; a key never seen
under any prop value is goal 3, and its "presence not seeded" entry covers it (`Revisions.temp`
while the container has no temporary accounts). *(My call: a gate seen to be wrong is as much a
binding bug as a decode failure; its fix changes what the selection sends, which is allowed
before 1.0 and goes in a binding pull request, see Pull requests.)* Goals 2, 3, 6 and 7 fail
unless the table lists them.

### The table of accepted differences

Kept by hand in the spec, as `WriteActions` and the apidocs `Unreproducible` table are: entries
keyed by module and label (or key path, for an unread key), each one of:

- **omission not seeded:** the state in which the server omits the key and the PHP reason
  (class and method);
- **presence not seeded:** the state in which the server sends a key the oracle never saw;
- **deliberately unread:** why the binding does not read the key (a known gap, the raw tier).
  *(My call:)* one entry may name a whole subtree (`query.namespacealiases`, `paraminfo`'s
  `modules[].parameters[].templatevars`) only when the binding reads no key under it; inside an
  object the binding reads in part, each unread key is its own entry, so a new key next to read
  ones still fails. A subtree entry fails goal 7 once the binding reads any key under it.

Goal 7 keeps it honest: an entry whose difference no longer occurs fails, so a new state in the
catalogue retires its entries.

### The report

Each run writes `target/response-oracle/{module}.json` (observations and inferences) and
`target/response-oracle/summary.md` (every finding and every table entry used). Nothing under
`target/` is committed.

**The observed shapes as JSON Schema** (owner's decision): each run also writes
`target/response-oracle/schema/{module}.schema.json`, one JSON Schema (draft 2020-12) per module
describing what the oracle observed, rendered from the check's internal model (the comparison
never reads the schema). Standard keywords carry what JSON Schema can say: types (a number the
server may send as a string is `"type": ["integer", "string"]`), nesting, arrays, and `required`
for a key no reader's row lacked and no entry accepts as omitted. *(Amended:)* `required` is one
list for all readers, not one per reader: the observations keep the readers of an absence, not of
a presence, so a reader that never saw a key's parent cannot be told from one that saw the key each
time; a key one reader's rows lack is not required, and `x-absent-in` names that reader. Annotations
under an `x-` prefix carry the rest, which validators ignore and other tools keep:

- the gate: the prop values a key was seen with (`x-gate`; a request's `prop` is not in its
  answer, so a schema cannot condition on it with `if`/`then`, and a schema of one selection is
  derived from the gates, not written out per combination);
- a value that means none (`0`, `""`) as the binding's probe found it;
- the evidence: the seeded states and readers in which a key was absent, and the table entry that
  accepts a difference with its reason.

The schema is a trial of the format on real observations. The generation step that follows
reviews it and may adapt it, replace the annotations with a JSON Schema vocabulary of its own, or
propose another format; nothing in this project depends on its exact shape.

### Where it runs

Locally, for now (owner's decision): with the container up and `MEDIAWIKI4S_CONTAINER=1`, as the
other `Container` specs run; no CI job starts the container today (only `snapshot-refresh.yml`
does, to crawl). CONTRIBUTING.md gains the step: a pull request that changes a typed core read
binding, its model, `snapshots/core/` or `docker/` runs the oracle locally and says so in its
description; "the oracle must land green" means that local run. The report records how long each
phase took (container start is outside the spec; seeding, observing, probing), so whether to add
a CI job (on pull requests that touch those paths, or nightly) is decided later from measured
times. The estimate before any run is two to four minutes for the spec itself.

### Where it lives

`core`'s test sources, package `ua.org.wikimedia.mediawiki4s.oracle` (inside the library's package,
to read the package-private specs), tagged `Container`. The container's setup
(`docker/mediawiki/setup.sh`) gains the oracle's own accounts. CLAUDE.md's Testing section names
the spec and its table.

### Pull requests

1. Any binding the first run proves wrong on goal 1, 4 or 5 is fixed in a pull request of its
   own, with a scripted spec of the case, before the oracle lands (the oracle must land green).
2. The oracle: the spec, the catalogue, the table, the `specs` visibility, the container accounts,
   CLAUDE.md and the CONTRIBUTING.md step.

## Amendments (17 December 2026)

What the build decided beyond the design, and the owner's decisions it needed.

**The owner's decisions.** Two more kinds of entry accept goal 2:

- **none by value** (`NoneByValue`): the server always sends the key, and its none is a value
  (`0`, `""`, `false`, or an empty `[]` or `{}`) that the reader reads as none, as it does a missing
  key; the entry names the PHP method that always sends it. A collection's empty value counts, so
  an empty list is not an omission.
- **lenient** (`Lenient`): the server always sends the key, and the binding reads a missing one as
  none by the owner's choice. The one use is `session.UserInfo`'s rate limits, whose decoder runs on
  every login and must not break the session over one malformed limit.

The table so has five kinds: omission not seeded, none by value, lenient, presence not seeded
and unread. A presence-not-seeded entry names the key the decoder looked up (see goal 3 below),
or, for a decoder that walks its objects, the deepest path it read (its rows).

**Goal 1's tolerance.** A plain field whose key a row of some state lacked is not failed when a
sample of the same label and reader, with a row of that state, decoded unaltered: that row is
another variant the decoder reads without the key (a missing user's, an unblocked account's). The
report lists each such finding under "Tolerated" with its sample; a row the decoder cannot do
without fails its sample (goal 5).

**Goal 3 from lookups.** The probe alters only keys an answer holds, so a key never sent is never
altered and the reads cannot show it. Each decoder runs once more on a copy of each unaltered sample
whose objects record every key looked up, found or not (`Lookups`); a looked-up key that no answer
held is goal 3 at its own path. A decoder that walks an object instead of looking keys up (a model
read through upickle, such as the slots of `Revisions.content`) records the object's key only, so
for it the check stays the deepest read path: the field's key never appeared. That blind spot is a
known gap.

**The identity shadow.** A row is told the run's by its ids, title or user, which a request that
does not select them lacks. Such a request (but a baseline) also goes out as its shadow: the same
request with the prop values it sends and the module's identity values besides. The rows of the two
answers are paired by position, and a row is kept, labelled with its state, when its shadow's row
has one. A pair that does not align (another spec's write in between) is asked once more, and a
second misalignment is a refusal coded `unaligned`; a shadow's own refusal is coded
`shadow:{code}`.

**Refusals.** An observing request the server refuses (an `ApiError`) is recorded as a refusal of
its module, reader, shape and code. A hand-kept table, `OracleRefusals`, lists the expected ones
with their reasons (an anonymous reader without `deletedhistory`, `parsetree` beside the slots, a
side of `compare` whose text is hidden from the reader); it is checked both ways, as the table of
accepted differences is: a refusal no entry expects fails its module (its answer, and its evidence,
is lost), an entry no refusal used is stale. An unaligned pair and a shadow's refusal are never
expected.

**No sample.** A unit that no answer fed is the finding `NoSample`, failed: nothing of it was
checked.

**Gates without single-value evidence.** `presentWith` comes from the answers that sent one prop
value, else from those that sent the fewest. A gate check resting on the latter is not failed for
that reason; the report lists it under "Gates checked without single-value evidence".

**Seeded names.** A file's name cannot hold a slash, so a run's files are named `Oracle {run}-…`;
`Seeder.namesRun` tells the run's titles, names and files from others'.

**The container.** The oracle's accounts are in a group `oracle` with `noratelimit`, their bot
passwords with `highvolume`, so the seeding is not slowed by rate limits; `[[de:…]]` and `[[fr:…]]`
are language links through two prefixes the setup adds.

**The reused accounts.** The blocked and the hidden accounts persist across runs. Each run lifts
the block an earlier run left (through the generated `UnblockParams` and `wiki.request`: there is
no typed `unblock`), edits once as each, and blocks them again, the hidden one with `hidename`, so
each run has a revision of both inside its own window; an account found unblocked is fine. Only
that revision is in the account's state. Two seedings at once would see each other's unblocking
(which un-hides the hidden name for a moment), so the three container specs of one JVM share one
seeding (`OracleContainer.shared`, its failure kept and never seeded again). The hidden account
grows by one edit per seeding, and MediaWiki refuses `hidename` above `$wgHideUserContribLimit`
(1000) edits, so a container takes about 1000 seedings; past that the reblock fails
(`HideTooManyEdits`) and the container is taken `down` and `up` again.

**IP edits.** A run makes two anonymous edits (the IP-edit page and the deleted IP edit). MediaWiki
1.43 counts each anonymous edit twice against stock MediaWiki's limit for an IP address (8 per
60 s, which the container keeps), so a run takes 4 of the 8: two seedings fit in a minute, and a
third waits out `ratelimited` retries; the specs of one JVM share one seeding, as above.

**Deleted revisions with hidden parts.** Beside a deleted page whose first revision had its user
and comment hidden before the deletion, the catalogue has the same with them suppressed (both made
by the oracle's editor, so no anonymous edit is added): `alldeletedrevisions`' `suppressed` is
sent beside the hidden flag of each prop it is gated on (`user`, `userid`, `comment`,
`parsedcomment`, `content`, `sha1`, `slotsha1`), and only a suppressed user or comment shows it for
the first four.

**Forms.** A unit names the form of its module it is asked in (`main`, or another form's name), and
its answers' and refusals' shape carries it, so an expected refusal names its form and the same
label refused in another form is unexpected. `alldeletedrevisions` has a second form, the run's
pages by prefix, whose rows include the deleted IP edit's (`anon`) and the hidden parts of
another editor's revisions.

**Waits.** The seeding waits, each bounded and failing loudly: for recentchanges to hold the rows
of a page's edits before deleting it (they are written after the edit's answer), for the rows of
the deleted pages to be gone, for the links updates of the purged pages, and for the search index
to find every page of the run. The lists of every run's rows (`logevents`, `recentchanges`,
`allrevisions`) are read back only to the seeding's start, less a margin for the wiki's clock, so
they do not grow with the container's age; `usercontribs` and `alldeletedrevisions`, which list the
editor's rows, likewise. `summary.md` sums each kind of wait (count, total, longest), so a slow
seeding can be attributed.

**States reached.** After observing, every state of the catalogue must label a kept row of some
module, except those `Catalogue.Unobserved` names with a reason (an interwiki title, answered beside
the pages); `summary.md` ends with the count of rows per state.

**Entry points and forms.** Besides each binding's main form, `AllUsers.active` (`recentactions`),
`Backlinks.throughRedirects` (`redirlinks`) and `Search.answers` (`searchinfo`) are units of their
own, which take only their own answers. `compare` is also asked with a side given as a text, for
pairs of hidden, suppressed and deleted revisions in both orders, and for the ordinary revisions
reversed (`prev`, `next`); `parse` for a text and for a revision whose text is hidden or suppressed;
`paraminfo` for `main`, `query+revisions`, `query+info` and `login`; `list=users` also for a
name without an account and an invalid one.

**Excluded.** `Revisions.history`, `historyWithPage` and `ImageInfo.history` read the same `Fields`
as their prop forms, which the oracle checks; their paging is the pager's and is not observed.
`AllDeletedRevisions.ofPage` and `AllRevisions.byUser` send the same props over another filter, so
their rows are read by the same fields. Warnings are not probed: no binding reads them as fields.

**Follow-ups.** An old file version hidden by revision deletion (`imageinfo`'s `filehidden`,
`userhidden`, `commenthidden` stay presence-not-seeded until the catalogue hides an `oldimage`); a
search hit through a redirect or in a section (`redirecttitle`, `sectiontitle` and their snippets);
temporary accounts (`temp`), which the container has off.

Settled afterwards ([2026-12-18-oracle-followups-design.md](2026-12-18-oracle-followups-design.md)): the old file
version is seeded, and the search hit's keys are never sent by the stock engines.

## Left to the builder

The classes and their names, the alteration set beyond the five listed, how key paths are written,
the report's layout, the names of the schema's `x-` annotations, how continuation and batching are
arranged per module, how `search` gets its seeded pages into the search index before it is asked
(the container's job queue), the exact accounts added to the container, and the test names.
