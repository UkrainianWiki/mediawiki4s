# Bindings generated from metadata: design

**Status:** approved 2027-01-02, with the corrections of
[the plan](../plans/2027-01-02-binding-metadata.md) ("Corrections to the design"). The owner chose on 2027-01-02 to generate bindings from metadata files
instead of writing one-time drafts. It takes the place of two pieces planned apart: the answer keys
of modules without a binding, and the bindings of the most used lists.

## Intent

40 of the 123 modules of `core` have a typed answer ([coverage](../../coverage.md)). The request
side of every module is generated from its snapshot; the answer side is written by hand, and its
facts are then repeated in other tables (`id-keys.tsv`, `apidocs`' typed bindings, the response
oracle's modules).

Most of a binding is regular. In the bindings with selectable fields, a rough count (by pattern
over the sources, 2027-01-02) finds 293 fields made by `required`, `optional`, `optionalId` or
`flag`, and 13 by `computed`; uses of shared helpers such as `actorByFlags` are not in it. So the
facts of a module's answer go in **one metadata file**, and the binding is generated from it. What
the container shows is recorded into the file by program; what it cannot show is filled in by a
person or an agent, and the file says which is which.

The [oracle's design](2026-12-17-response-oracle-design.md) named generation as the project after it.

## Goals

1. Record any read module of a container wiki, with or without a binding.
2. One metadata file a module, filled from the recording as far as it goes.
3. Generate the binding's fields, its `default` and its usual entry points from the file.
4. Nothing guessed in silence: a fact nobody settled is `?`, and the generator refuses the module.
5. The other tables read the same file, for the modules that have one.
6. Measure it on modules whose bindings exist, before any new binding relies on it.
7. Then bind `blocks`, `watchlist`, `allimages`, `filearchive`, `protectedtitles`, `querypage`.
8. Then record the modules of extensions, from a container that has them.

## Non-goals

- Moving the existing bindings over. That is decided after the trial, by itself.
- Writes (`action=edit` and the like): their answers need a scenario for each state.
- Recording from live wikis.

## Anti-goals

- A format that grows until it is a second language. What is irregular is written in Scala.
- A recording that overwrites what a person settled.
- A committed file that holds what a server answered. Metadata has key names, types and states,
  never values; recordings stay under `target/`; fixtures have made-up values.

## Approaches

1. **Metadata files and generated bindings (chosen).** The facts are kept once and stay useful: for
   links, examples, checks, and the next MediaWiki. The cost is a format to maintain.
2. **A draft written once from a recording.** Less to build, but the facts are lost in the code
   after the first day, and the other tables stay hand-kept.
3. **Generating from the PHP source.** The source shows when a key is left out, but reading PHP by
   program is fragile. It stays the way a person settles a `?`.

## Design

### 1. Recording a module without a binding

`OracleModule` takes its requests from a binding's units. A module without one gets an entry made
from its snapshot: path, prefix, prop values and defaults, and whether it is a list or a prop. Its
requests are raw (tests may use the raw tier): each prop value alone, all together, MediaWiki's own
examples, and, for a prop module, the same pages without it. Nothing is probed, as there is no
decoder.

Hand-written for each module, in a small table:

- the states its rows need, beyond those the catalogue has;
- the parameters that find the seeded rows;
- prop values that cannot be asked together, or that a reader may not ask.

States to add for the six lists:

| Module | State |
|---|---|
| `blocks` | a partial block (pages and namespaces), a block of an address range, one without end |
| `watchlist` | watched pages, one watched until a date, one changed since the last visit, one whose change has its user and comment suppressed |
| `protectedtitles` | a title protected against creation, with and without an end |
| `filearchive` | a deleted file; one with its parts hidden, one with them suppressed |
| `allimages` | none: the catalogue's files |
| `querypage` | a special page with live rows (cached ones need `$wgMiserMode`, which the container has off) |

A watched page with an end needs `$wgWatchlistExpiry`, which the container has on. An anonymous
reader has no watchlist, so that module has facts of two readers only.

The facts go to `target/response-oracle/{path}.json` in the format the oracle writes now, with more
members: where the rows are, how many were kept for each reader, which prop values a reader got no
answer for, whether a key's prop values were asked alone, whether it was ever `false` or a time, and
the kinds whose seeded ids or names all or some of its values were. An entry here is removed when
its module gets a binding, whose own entry takes over; a spec fails while a module has both.

### 2. The metadata file

`codegen/src/main/resources/bindings/{set}/{path}.tsv`, text that a review reads line by line. A few
lines at the head name the shape (list, prop or call), where the rows are, the `default` selection
where it differs from the prop parameter's own default, and the readers that the last recording got
no answer for. Then one line a key:

| Column | Holds |
|---|---|
| `key` | the key, or its path for a nested one (`restrictions.pages[].id`) |
| `group` | the selection it belongs to (`ids`), where that is not the prop value's name |
| `field` | the field's name in Scala where it differs (`newpage` for `new`) |
| `prop` | the prop values that bring it, or `always` |
| `type` | `PageId`, `PageTitle`, `Instant`, `String`, …, or a shared reader by name (`actor`) |
| `presence` | `always`, `optional`, `flag`, or `none-if-empty` (0 or `""` means none) |
| `basis` | for type and presence each: `recorded`, `table` (a `*` line of `id-keys.tsv`) or `source` |
| `note` | why, and the place in MediaWiki's source; it becomes the field's scaladoc |

What the recording fills in by itself:

| Recorded | In the file |
|---|---|
| A key missing in some state | `optional`, the state in the note; only suggested for an id, a text or a time, whose 0 or `""` may mean none too |
| A key never missing | presence `?`: a recording cannot prove "always" |
| `true` or missing | `flag`; in a nested object only suggested, and its prop values always: another state can show more |
| `true`, `false` or missing | `optional`, the state in the note: a missing key is no `false` |
| 0 or `""` seen | presence `?`, with that remark in the note; a plain number's 0 is a number and suggests nothing |
| A key that every answer has, where a module has one prop value or some brought nothing | `prop` `?always`, the values in the note |
| Another key, where some prop value brought nothing | its prop values only suggested |
| Texts that are times | `?Instant`; where some are not, `?` |
| A JSON string or number of no known kind | `String` or `Long`, with basis `recorded` |
| A key with a `*` line in `id-keys.tsv` (`pageid`, `ns`, `revid`, …) | that kind, with basis `table` |
| Another key whose name suggests an id, a title, a user or a time (values that match support it, and alone suggest nothing for a number) | the kind as a suggestion, `?PageId`, open until a person confirms it |
| A text whose values, all or some, match names of one kind (`by`, `name`) | that kind as a suggestion: texts are seldom equal by chance |
| `user` with `anon`, `temp`, `userhidden` | `actor` |
| Two types for one key | type `?`, and the types of the keys under it only suggested, as in an object whose keys differ between rows (`logparams`) |

`sbt "recordBinding {set} {path}"` writes a new file, or merges into an existing one: it adds keys that
are new and fills in what is `?`, and it never changes a settled cell. Where a recording contradicts
one, it reports the line and fails.

### 3. What is generated

`generateModules` writes `generated/{Module}Binding.scala`: the fields with their gates, types and
scaladoc, a model for each nested object, `default`, and the entry points of the shape in
[core's CLAUDE.md](../../../api/core/CLAUDE.md) (`apply()`, `apply(fields)`,
`apply(fields, params)`, and the generator where the module is one).

The public name stays in a hand-written file, `modules/{Module}.scala`, as it is now for the
parameters. For a regular module it holds the scaladoc, the tier line and the exports. An irregular
one is an object that exports the generated fields and adds its own: a joined field, a check before
sending, an entry point such as `history`. The generated file is never edited.

A column or a word is added to the format only when three modules need it.

### 4. Who else reads the file

- **`id-keys.tsv`:** for a module with a metadata file its lines are taken from there, and a spec
  refuses lines in both places. `mwx` and the links in `apidocs` follow.
- **`apidocs`' typed bindings:** which prop value belongs to which field.
- **The response oracle:** the module's entry, so that the generated decoder is probed against the
  container as the hand-written ones are.

### 5. The trial, and the decision

Four modules that have bindings: `allusers`, `recentchanges`, `logevents` and `usercontribs`.
Their own lines of `id-keys.tsv` are hidden from the recording. On a branch that is not merged:

1. **Recording alone:** each cell it filled in is compared with the existing binding.
2. **Completed file:** the `?` are settled from MediaWiki's source, not from our binding. The
   generated object takes the place of the hand-written one, and the module's existing specs, the
   oracle and the compiler's check of the row types run unchanged.

We go on when no cell filled in by the recording is wrong, at least three quarters of the cells
needed no person, and the existing specs pass with only the irregular parts written by hand.
Otherwise the generator stops there; the recording and the metadata stay, as the key lines need them
anyway. A rule written to fit one of the four is noted as such. The figures go in `docs/research/`.

### 6. The six lists

Each is recorded, its `?` are settled with the place in the source cited, and it passes the same
checks as any binding. `querypage` has rows that differ by special page, so part of it may be written
by hand. The metadata and the generated files go in a pull request first; the hand-written files,
fixtures and specs follow.

### 7. Extensions

A second container, apart from the shared one, with the extensions that the scripts of the wikitext
modules already fetch (Wikibase, PageAssessments, GeoData) or that MediaWiki's image has
(AbuseFilter, PageImages, TextExtracts); ProofreadPage after them. It gives key lines first;
bindings only where a bot needs one. `GlobalUsage`, `SiteMatrix`, `CentralAuth` and `PageViewInfo`
need several wikis or a service, and stay lines written by hand. This part gets its own plan once
the trial has been decided.

## Where things go

The recorder is in `core`'s test sources, in the package `oracle`, and writes its facts as JSON under
`target/`. The metadata, the merge and the generator are in `codegen`, which has the snapshots. They
meet only in that JSON, so `codegen` does not depend on `core`'s tests. CI needs no container: it
checks that the generated files follow from the metadata, as it does for the parameters.

## Order

| Pull request | Holds |
|---|---|
| 1 | Recording without a binding; the states of the six lists |
| 2 | The metadata format, `recordBinding` and the merge |
| 3 | The generator, and the trial's figures |
| | **Decision** |
| 4 | Metadata and generated files of the six lists; the key lines read from metadata |
| 5 | Their public files, fixtures and specs |
| 6 | `apidocs` and the oracle read the metadata |
| later | The container with extensions, and whether existing bindings move, each by its own plan |

## Risks

- **A state nobody thought of.** A key missing only there is not seen missing. That is why "always"
  is never recorded, only settled from the source.
- **Checking a recording with itself.** The oracle finds less in a binding made from its own
  observations than in one written from the PHP. The settled cells, with their source, are the
  independent part, and a review reads those.
- **The shared container.** New states must not change what other specs see: a title protected
  against creation and a watchlist belong to the run's own titles and the oracle's own account.
- **What looks plain.** A number with a fraction seen whole only, and an id or a name that neither its
  key nor a seeded value tells, are settled as `Long` and `String`; so is a key that has another
  JSON type only in a state that was not seeded (`sha1`, which is `false` in an old row without a
  hash). The review looks for them.
- **Values that fit by chance.** Ids in a small wiki are small numbers, so a page id can equal a
  user id. A match of values only suggests a kind, and for a number only one that its name tells.
