# One way to make a binding: design

**Status:** approved 2027-01-02. It goes on from
[the metadata design](2027-01-02-binding-metadata-design.md) after its trial, and takes the place of
that design's sections 2, 3, 5 and 6 and of its order. Recording, and the container with extensions,
stay as they are there.

## Intent

The trial generated bindings for four modules that had one
([figures](../../research/2027-01-02-binding-metadata-trial.md)). It missed the limits set for it:
4 of the 411 cells settled by recordings were wrong, 62% of the cells needed no person instead of
75%, and the specs passed only after corrections. Two more measurements followed:

- **Rows through MediaWiki's own code.** Made-up rows were given to the PHP that turns a row into an
  answer. Of the 100 keys outside the log parameters this alone agrees with the settled files in the
  `prop` of 100, the type of 98 and the presence of 69; of 95 with one rule about 0 and `""`.
- **Counts on five public wikis** (about 269,000 rows, read on 2027-01-02). None of 63 facts "always sent" was
  contradicted. Four types were, all inside log parameters.

So most facts can be had by program, and the owner decided on 2027-01-02 that:

- modules are uniform: all are generated from metadata, not some by hand and some not;
- the size of generated or recorded text does not matter;
- a description says what a field means, and never names PHP methods.

## Goals

1. Every module that answers with rows has a metadata file, and its fields come from it.
2. The facts come from MediaWiki's code and database by program; a person decides names, order,
   descriptions and what is irregular.
3. A generated binding is at least as good to use as one written by hand.
4. A selection can't mislead: what it reads, it has asked for.
5. A new MediaWiki version shows what changed in every module without reading its source again.
6. The file says which database column a key comes from, so that answers, dumps and replicas can be
   put together.

## Non-goals

- Modules whose answer isn't rows: one object (`parse`, `compare`, `expandtemplates`, `siteinfo`,
  `userinfo`, `globaluserinfo`), a tree of its own (`sitematrix`, `wbgetentities`), and writes. They
  stay by hand until a design of their own.
- Typed log parameters. They stay raw JSON: the same key has different types in different logs.
- Code that joins answers with dumps or replicas. This design only records the columns.

## Anti-goals

- A green check that proves less than it says: each fact names what it rests on.
- Two places to edit one fact.
- A committed file with what a server answered. The rows are made up, and results hold key names,
  types and states only.

## Approaches

1. **All row modules generated, with a thin layer by hand (chosen by the owner).** One place to look
   and one check for all. The cost is moving 34 existing bindings and some renamed fields, which is
   cheap only before the first release.
2. **Only new modules generated.** Less work now, but two kinds of bindings for good, and a new
   MediaWiki version checked for half of them.
3. **No generated code: the facts only check bindings written by hand.** The best control of each
   binding, but every fact is then kept twice.

## Design

### 1. Where a fact comes from

| Source | What it settles | Basis in the file |
| --- | --- | --- |
| Rows through MediaWiki's code (section 2) | `prop`, type, presence, columns | `rows` |
| Recording from the container | what the rows can't reach; a check on them | `recorded` |
| A `*` line of `id-keys.tsv` | the kind of a common key | `table` |
| A person or an agent reading the PHP | what is left; closed lists of values | `source` |

- Two sources that disagree are an error that names the key and both. A person settles it, and the
  note says why.
- **Real wikis settle nothing.** Counts from them are a cross-check run by hand, one request at a
  time. They find old data and extensions that no container has.

### 2. Rows through MediaWiki's code

The experiment's scripts become a tool of the repository: PHP and a shell script under
`docker/mediawiki/rows/`, run in a container of its own without a network. The facts are written as
JSON under `target/`, beside the recordings, and `codegen` merges them.

- **A module with a method for one row** (`extractRowInfo`, or `extractOutputData` in `watchlist`)
  gets rows directly. Every module, those too, also gets real requests inside PHP with rows in the
  database.
- **Rows:** random possible rows with each column changed to every value its type allows, and every
  pair of values on a few base rows. Values are null, 0, empty, ordinary and old, all sixteen
  combinations of the hidden bits, and dangling references. Readers are anonymous, a sysop and a
  suppressor. Not all combinations run: their number is too large.
- **Ids of different kinds have ranges of their own,** so that equal numbers mean the same thing. The
  user id that a central provider gives differs from the local one, as it misled the experiment.
- **By hand for a module:** which rows are impossible, each with its reason, and the rows a request
  needs. A key missing only in impossible rows doesn't become `optional`; the note lists them.
- **By hand once:** what each column of the schema holds (`PageId`, `UserId`, a time).

When the rows settle a cell:

- **Type:** the JSON type, with the kind of the column that the value comes from. Two kinds, or none
  for a number that changes with no column: open.
- **`always`:** only if the key was in every possible row and every statement and both ways of every
  `if` of the code that builds a row ran. Otherwise it is suggested (`?always`).
- **0 or `""`:** for an id, a time, a user and a title it means none. For a text or a count it is a
  value. `Namespace` 0 is a value.

"Always" still rests on the values chosen. The coverage and the wikis' counts make it credible; they
don't prove it.

### 3. The metadata file

The columns of the first design stay, with these changes:

| Column | Change |
| --- | --- |
| `doc` | New. One or two sentences on what the field means, for its user. The generator refuses a field without one, and a text with `::` or `()` |
| `note` | Evidence only: the place in the PHP, the states. It never reaches the code |
| `column` | New. The database columns the value comes from, `-` for a computed one |
| `prop` | Parts are joined by `&`, alternatives in a part by <code>&#124;</code> (section 4); `always` may be a part |
| `since` | New. The first MediaWiki version that sends the key, where that is later than 1.35, the oldest that `core` supports |
| `type` | Also `one-of:Name`, a closed list of values, and the name of a shared record |
| `basis` | Also `rows`; and a third part, for `prop`. `column` needs none: only the rows fill it |

- **The order of the lines is the order of the fields.** New keys are added at the end; a person
  moves them. The row's own id comes first.
- **Closed lists** are in the head: `# ChangeType: edit, new, log, categorize, external`. They become
  an enum. A value outside the list fails the row and is named, as now. Only a list that extensions
  can't add to is closed.
- **Shared types** have a file each under `bindings/{set}/records/`: a record such as the block of a
  user (`users`, `allusers`) or an enum such as the kind of a change (`recentchanges`, `watchlist`).
  The keys of a record may lie in the row itself; its head then names the key that shows it is there
  (`blockexpiry`). The Scala types stay where they are (`model.UserBlock`), and the new modules use
  the existing ones, those of `imageinfo` for `allimages` too.
- **Joined groups** are in the head: `# group visibility: actionhidden, userhidden, commenthidden`.
  Their keys stay selectable singly.
- **Older versions.** A key with a `since` is none where it is missing, a boolean too: the version may
  be older. What is known of it comes from the version scan and from `--compare` (section 7).
- **Old data.** A person may settle a cell against the rows, with the reason in the note: `sha1` is
  `""` for some old rows that no code of 1.47 writes, and means none.
- **Log parameters** are one line of type `Json`.

Generated scaladoc is `doc`, then the prop value that brings the field, then a sentence made from the
presence ("None where the wiki has none or hides it"). MediaWiki's own help text of the prop value is
the start for an agent's draft of `doc`; a person reads every one in the review.

### 4. A selection can't mislead

In the trial the group `hidden`, selected alone, asked only for `details`, so a hidden user read as
not hidden. The reason is that `prop` didn't tell two cases apart:

- **Alternatives:** each of `ids` and `title` alone brings `actionhidden` in every row that has it.
- **Parts:** for `suppressed` each prop value adds its own share, so one alone tells less.

The rows tell them apart, by asking for each prop value alone:

| What the rows show | In the file |
| --- | --- |
| The value alone gives the key in all rows that have it | an alternative |
| It gives only some, and another gives them all | left out of `prop`, told in the note (`details` for `actionhidden`) |
| No value alone gives them all | parts: the smallest set that does, with its alternatives |

So `suppressed` of `logevents` is <code>ids&#124;title & user&#124;userid & comment&#124;parsedcomment</code>,
`params` is <code>details & ids&#124;title</code> (with `details` alone an entry without parameters lacks
the key instead of having `{}`), and `suppressed` of `usercontribs` is
<code>always & comment&#124;parsedcomment</code>. Then:

- **Parts are all asked for;** of the alternatives in a part, one is, and one that the selection asks
  for anyway comes first.
- **A flag may be selected alone,** and the request then asks for what it is about.
- **A check for every field and group,** joined groups and `default` too: over all possible rows and
  readers, its fields have the same values when only its own prop values are asked for as when all
  are. A difference stops the module.
- **The check is a second run,** after a person has settled the groups. It writes a fingerprint of
  each group's keys and `prop` into the head. The generator computes it again and refuses a file
  whose groups have changed since, so CI sees a stale check without a container.
- A module whose code the rows can't reach (the packs, for now) has `unchecked` there, and a spec
  lists these modules.

### 5. What is generated, and the thin layer

Generated, in `generated/{Module}Binding.scala`: fields, groups, enums, nested objects, `default` and
the entry points of a list, a generator and a prop module. Changes to the trial's generator:

- prop modules, and rows at a nested path (`query.querypage.results[]`);
- **a module without a `prop` parameter** (`allpages`, `links`) has a fixed row: one case class with
  its reader, and the entry points without a selection. The head names the model, so that existing
  ones (`PageLink`, `PageEntry`) keep their names;
- a boolean that MediaWiki always writes stays `always` in the file, but a missing one reads as
  false, unless it has a `since`. A row then doesn't fail for it, and the oracle still reports the
  key as missing;
- a group may be named `size`, and the parameters' class is named through the public package, both as
  on the trial's branch.

By hand, in `modules/{Module}.scala`, in this order and nothing else:

1. the scaladoc and the tier line;
2. the export of the generated object;
3. typed rows and conversions to records (`Change`, `toRecord`);
4. entry points that check or build their parameters (`byUser`, `history`);
5. fields computed from several keys (`Revisions.content`) and settings of the engine (`pageLimit`).

A spec holds every module to this shape and lists the modules with parts 3 to 5, each with its
reason.

**`querypage`** is the irregular one of the six. Its common row (`value`, `ns`, `title`, `timestamp`,
`databaseResult` as JSON) is generated. By hand it gets an entry point that also gives whether the
results are cached and since when, and a page that the wiki has switched off is an error, not an
empty list. Its rows run over one special page of each form.

### 6. Who else reads the file

As in the first design: `id-keys.tsv`, `apidocs`' typed bindings and the oracle take a module's facts
from its file, and a spec refuses the same fact in two places.

### 7. A new MediaWiki version

`recordBinding` with `--compare` runs rows and recordings against another image and writes nothing.
It lists keys that came, went, or changed their type, presence or `prop`. It is run with each refresh
of the snapshots.

### 8. Moving the existing bindings

34 modules answer with rows: in `core` 15 with a selection and 10 with a fixed row, in the packs 4 and
5. Those with a selection go first, a few at a time, those that share a record together. For each:

- the file is made from rows and recording without looking at the binding, then compared with it;
  each difference is settled from the PHP and told in the pull request;
- existing specs pass unchanged but for renames, new fields and corrected facts, which the pull
  request lists;
- our names, groups and descriptions are kept unless the new one is better;
- what older versions lack is kept as it is now: `tempexpired` and `autoblocking` of a block stay
  none before 1.46, and never read as false;
- the bots and `mwx` compile and their specs pass.

**Packs:** the container lacks most of their extensions. Their files are filled from the PHP, with
basis `source` (in the trial 1 of 235 such cells was wrong, by a reading that knew the answers), and
get `rows` or `recorded` when the container with extensions exists.

## The decision after the six new modules

`blocks`, `watchlist`, `allimages`, `filearchive`, `protectedtitles` and `querypage` come first.
Before the existing bindings move, the owner sees:

| Measured | Limit |
| --- | --- |
| Cells settled by program that an independent reader finds wrong | none that gives a wrong value without an error; the others are counted |
| Cells settled by program, without groups | no limit; reported by column |
| Work by hand for a module: lines of rules and rows, names, descriptions | no limit; reported |
| A selection that misleads | none |
| The binding read as its user would, by a reader who did not build it | every point raised is fixed or told |

The independent reader gets the PHP and the finished binding, not the notes. They read every cell
that the rows settled as `always` or as a plain `Long` or `String`, where errors hide, and a random
third of the rest.

## Where things go

- **#323** (the format, the recording's merge) lands as it is: nothing is generated from it yet, and
  the changes of section 3 are easier to review on top of it.
- **The trial's branch** gives its generator and its note. The trial's files aren't kept in the
  repository: they are an older format, and the four modules get new ones in section 8. The note is
  reworded where it names them.
- **CI needs no container.** It checks that the generated files follow from the metadata. The facts
  of the rows stay under `target/`; the merged cells, the coverage and the fingerprints of the group
  check are in the metadata file's lines and head.

## Order

| Pull request | Holds |
| --- | --- |
| 0 | #323, and the trial's note |
| 1 | The rows tool, for the four modules of the experiment, and a note with its figures and the wikis' counts |
| 2 | The format's changes, the merge of rows, the generator |
| 3 | Files and generated code of the six new modules |
| 4 | Their public files, fixtures and specs |
| | **Decision** |
| 5 | `id-keys.tsv`, `apidocs` and the oracle read the files; `--compare` |
| 6 and on | Existing bindings, generated code first, then the hand-written part, a few modules at a time |

All of it comes before the first release, since fields are renamed.

## Risks

- **Private methods of MediaWiki.** `extractRowInfo` may be renamed in a later version. Real requests
  don't depend on it, so the tool falls back to them and says so.
- **SQLite in the container.** It stores types more loosely than MySQL. The experiment gave numbers
  as SQLite returns them and texts as MySQL does, with the same answers; the tool keeps that check.
- **A rule for impossible rows that is wrong** hides a real state. Each has its reason and place in
  the PHP, and the reviewer reads them; the wikis' counts are the check.
- **Moving bindings breaks bots.** They are compiled and tested in each pull request, and a flag or
  an id that changes its meaning is named in its text.
- **Descriptions drafted by an agent** can be plausible and wrong. The independent reader checks them
  against the PHP.

## Left to the builder

Names of scripts, classes and the JSON's members; how coverage is counted; which existing modules
move together; the wording of the generated sentence about none.
