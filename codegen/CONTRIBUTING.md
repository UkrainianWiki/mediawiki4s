# Changing what is generated

## Generated code

The request classes under `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/generated` and
their examples under `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/generated` are
generated from the snapshots in `snapshots/`, and so are the docs resources under
`api/apidocs/src/main/resources/` and MediaWiki's examples as code under
`api/apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/generated`. The objects of the
database dumps' tables are generated from `snapshots/tables/`
([The dump tables](#the-dump-tables)). A generated file is never edited by hand: change the
snapshot or the generator, run `sbt generateModules`, and open the result as a pull request of its
own, apart from the hand-written change ([Pull requests](../CONTRIBUTING.md#pull-requests)). A snapshot file is never edited by hand either: it is what the
crawl recorded.

`sbt generateModules` runs the `codegen` project (`codegen/run generate`), then the `apidocsGen`
project (`apidocsGen/run`), then `scalafmtAll`. For every `snapshots/{set}/` that has a `set.json` it writes one `{Module}Params.scala` per module that
is neither internal nor a format, the set's registry (`ModuleRegistry` for `core`) and, under the
set's `testOutput`, `{registry}Examples.scala`; when `set.json` names a `docsOutput`, it also
writes the set's docs resource `docs.json` there. Each `.scala` file starts with a header that names
its snapshot file. The scaladoc of a generated class (the class, its setters, its enum cases and the
`@param` lines of its `apply`) is the module's recorded help, beside the generated facts (wire name,
type, limits, default); a set recorded without help has the facts only. `docs.json` holds, for each
generated module, its code names (class, setters, enum cases), the facts of its parameters and the
text of its help, in a form a program reads; it is the resource of the published project `apidocs`
(`mediawiki4s-apidocs`), whose code (`ApiDocs`, `Snippet`, `Explain`) is hand-written. Everything
is checked before anything is written: the generator changes only `.scala` files in its output directories and
`docs.json` in a `docsOutput`, removes the ones it no longer generates, and stops on a `.scala`
file there without its header, on a symbolic link and on file names that differ only in case. The
same snapshot, name files and generator give byte-identical files.

`apidocsGen` then reads the fresh `docs.json` of the built-in sets, those of `ApiDocs.Sets`
(`core`, `wikibase`, `wikimedia`, `wikisource` and `assessments`; not every set with a `docsOutput`), and writes each one's
examples (those of its help, without the ones `droppedExamples` lists or `excludedExamples` names)
as code: `{Set}Examples.scala` under `api/apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/generated`,
one entry per example, its query and a function that builds it through `Snippet`. It rewrites a file
only when its code changed, compared without layout, so a formatted file is left as it is.
`ExamplesSpec` compiles them and checks that each builds exactly its query's parameters with its
action's post, write and token type; an example that cannot (none today) goes in its
`Unreproducible` table with the reason. `ExplainSpec` checks that `Explain.check` finds nothing in
any example but those of its `Invalid` table (`emailuser#0`, whose required `subject` MediaWiki's
own example leaves out).

`snapshots/{set}/` holds `set.json` (hand-kept), `manifest.json`, one normalised
`modules/{path}.json` per module, with sorted keys and without help texts, and one
`help/{path}.json` per module with its help. The manifest names the set, its source, the MediaWiki
version, the date, the module paths, `droppedKeys`, `help` (`true` when every module has a help
file; a set recorded before the help was kept has neither the key nor the files), `unpairedHelp`,
`droppedExamples` and, when the recording dropped a value the set excludes, `excludedValues`. The
help is recorded in the same crawl as the modules, never written or edited by hand: two more
`paraminfo` passes with `helpformat=wikitext` and `helpformat=raw`, in English (`uselang=en`), give
each text in wikitext and the messages it was rendered from, kept together. A text is split into
its parts (a parameter's description, its notes, each value's text) only where
the split is certain; a text kept whole is listed in `unpairedHelp`, as `{path}` for a module's
description or examples and `{path}:{param}` for a parameter's texts. The recording filters the help
before it is written:

- an example is left out when an account it names is not a placeholder (`Example`, `ExampleUser`,
  `Alice`, `Bob`, `FooBot`, `WikiSysop`) or an address or range inside the documentation blocks
  (RFC 5737, a /24 or longer; RFC 3849, a /32 or longer): an account in a parameter of type `user`
  of its own module, or one that any value of its query or its description names through a user
  page or a link to one (`User:{name}`, `User talk:{name}`; an account's special page with the name
  as its subpage, `Special:Contributions/{name}`, `Contribs`, `DeletedContributions`,
  `EmailUser`, `Block`, `Unblock`, `CentralAuth`, `UserRights`, `ListFiles`, `Log/{name}` or
  `Log/{type}/{name}` (a subpage that is exactly a log type is a type, and outside a wiki link so
  is one that is a log type up to a space, a `?` or trailing punctuation; a link that starts with
  an interwiki or language prefix, `[[w:Special:Log/…]]`, is a wiki link too), or as its `target` or
  `user`, `Special:Contributions?target={name}`, `&target=`, `wpTarget`, `Special:Log?user=`,
  before or after the page in one address; any unnamed or numbered argument of a template that
  links to an account, `{{user|{name}}}`, `{{u|…}}`, `{{ping|…}}`, ..., `subst:` or `safesubst:`
  before it, one holding a nested template call failing closed; in any case, with `_`, `+`, a
  Unicode space or percent-encoding for a space, bidi marks dropped, read again with its HTML
  comments dropped (an unclosed one to the end) and with their markers alone dropped, and after up to
  three rounds of decoding its entities, `&#58;`, `&nbsp;`, `&amp;` and the HTML5 names of the
  characters a name or a link is told by, `&colon;`, `&sol;`, `&ensp;`, and each run of
  well-formed percent escapes, even beside a malformed `%`; a named reference the filter does not
  know in a link target, a template call, a URL or an example's query fails closed); an example
  `set.json` lists in `excludedExamples` is left out too;
- any other text of the help that names an account so (a description, a note, a value's text)
  makes the crawl fail, naming the help file and the place in it but not the name, before anything
  is written: the filter is fixed, never the file; `Snapshot.read` runs the same check on every
  help file it reads, and a help file names every parameter of its module file or none. So a
  filter that is tightened can find a name in help already stored: `Snapshot.read`, and with it
  `sbt generateModules` and CI's `generated` job, then refuses that set's help, naming the file and
  the place, until the set is recorded again with the new filter (`core` from the container, the
  Wikimedia sets by hand, as [Extension packs](#extension-packs) says). Run `sbt generateModules`
  on a change of `HelpFilter` before opening it, and record the sets it refuses in the same pull
  request;
- a parameter recorded as a plain string (`enumsAsString`) keeps no text of its values;
- the text of a module whose help is under a licence the project cannot carry is left out; its
  help file keeps the licence and the help links. A `licensetag` is compatible when it is an id of
  `HelpFilter.CompatibleLicences` or an SPDX expression over them (`HelpFilter.compatibleLicence`):
  `A OR B` when either is, `A AND B` when both are, parentheses grouping, `A WITH {exception}` read
  as `A`; a tag that is no well-formed expression is not;
- a licence link on a loopback host (the container's own page) is not kept.

Every example left out is listed in `droppedExamples` as `{path}#{index}` (its position in the
module's help, from 0), a module's text left out as `{path}#licence`. The crawl that writes them,
`MEDIAWIKI4S_CONTAINER=1 sbt "snapshotParamInfo core"`, reads `paraminfo` anonymously from the stock
container (`scripts/mediawiki-container.sh up`; the endpoint from `MEDIAWIKI4S_CONTAINER_URL`, by
default `http://localhost:8080/api.php`), refuses an endpoint that is not on a loopback host,
follows no redirect, and fails when the wiki's version does not match the `mediawiki` of `set.json`.
An unchanged wiki leaves the tree unchanged. Its one line of output gives the module count, the
version, the help files, the unpaired texts, the dropped examples and the dropped keys.

The `generated` job of the `Build` workflow runs `sbt generateModules` and `sbt coverageReport` on
the pull request (so a change that alters `docs/coverage.md` carries it) and fails
when `git status` then shows any modified or untracked file: generated sources that differ from the
snapshot, or a source file that is not formatted (`sbt generateModules` also formats). Run
`sbt generateModules` locally on Java 21 (Temurin), the major version CI uses: the generator's word
splitting, capitalisation, identifier check and escaping all use the JDK's Unicode tables, so
another major could render a different file and the job would fail for a tree that is up to date.
The job name `generated` is stable, so a branch ruleset can require it.

The snapshot is refreshed by the `Snapshot refresh` workflow, which a maintainer starts by hand from
the Actions page, on `main`. It starts the stock container, records `paraminfo`, regenerates, and
when anything changed pushes the branch `snapshot-refresh`, opens or updates a pull request and
starts `Build` and `Private strings` on that branch. It stages only `snapshots/` and the generated
directories named by each `snapshots/*/set.json`, and fails if anything else is modified. The branch
is replaced on every run, so a commit of a person's on `snapshot-refresh` would be lost: the
workflow refuses to push while the branch has a commit, not on `main`, whose author or committer is
not the workflow's own (`snapshot-refresh@example.org`); an amended commit keeps its author, so the
committer counts too. It pushes with a lease on the commit it checked
(`--force-with-lease=refs/heads/snapshot-refresh:{commit}`, or that the branch is absent), so a
commit that reaches the branch between the check and the push is not overwritten: the run fails
instead. A failing `git` command stops the step. Merge or remove such commits before the next run;
to fix a refresh, commit the fix to a branch of your own, not to `snapshot-refresh`. The pull
request body names the run that made it and the MediaWiki version, which must be a plain
`1.47.1`-style number.

The repository owner has to enable "Allow GitHub Actions to create and approve pull requests"
(Settings, Actions, General, Workflow permissions) before the workflow can open its pull request;
until then a run pushes the branch and fails at that step. To run it weekly, once the setting is on,
add this under `on:` in `.github/workflows/snapshot-refresh.yml` (it is left out so that no scheduled
run fails before the setting exists):

```yaml
  schedule:
    - cron: "17 4 * * 1"
```

Also for the owner: no ruleset may block the workflow's token from creating or force-pushing
`snapshot-refresh`, and, because that branch is force-pushed, a ruleset that requires approval
should dismiss stale approvals on new pushes (or require approval of the most recent push).

### The name files

The files in `codegen/src/main/resources/` are kept by hand. All are tab-separated, one entry per
line, sorted (as plain text, by the whole line) and without duplicates; a line that starts with `#`
and a blank line are skipped; an error names the line number. The four `table-*.tsv` files are
described under [The dump tables](#the-dump-tables); the others are:

- `module-names.tsv`: `{module path}<TAB>{class name}`. Without a line a module's class is its name
  capitalised (`categorymembers` would give `CategorymembersParams`), because the API's names have
  no word boundaries. The class name is an identifier that starts with a capital and equals,
  ignoring case, the path's last segment or, to tell two modules apart, all the path's segments
  joined (`QueryTokens` for `query+tokens`); `Params` is appended to it.
- `open-enums.tsv`: `{family}<TAB>{module path glob}<TAB>{parameter name glob}`. The enumeration of
  a parameter that a line matches stays open (its setter takes a string too, and its enum has
  `Other`): use it for values that depend on a wiki's configuration or extensions (tags, content
  models, groups, rights). The family names the kind of value for the reader; in a glob `*` is any
  text, `?` one character and everything else literal; the parameter name is the unprefixed one,
  with a template's `{var}`. `NameFilesSpec` fails for a line that matches no parameter of any
  snapshot set, so a line that only another version or an unrecorded extension needs is kept as a
  comment line under the heading at the end of the file. `GeneratedSetBehaviours` fails for a
  generated enumeration whose openness is not what this file, a submodule list or the lack of values
  gives.
- `id-params.tsv`: `{module path or *}<TAB>{unprefixed parameter name}<TAB>{type}`, the type one of
  `PageId`, `RevisionId`, `UserId`, `GlobalUserId`, `LogId`, `RecentChangeId`, `BlockId`,
  `AbuseLogId`, `AbuseFilterId` and `FileArchiveId`. The `integer` parameter a line names
  takes that id type of `mediawiki4s-model` in its setter or argument of `apply` (a snapshot types
  an id only as `integer`), and its docs resource entry gives it as `idType`. A `*` line names the
  parameter in every module of every set; a module is a path or `*` alone, never a pattern.
  `sbt generateModules` fails when a line matches a parameter that is not an `integer` or two lines
  match one parameter; `NameFilesSpec` also fails for a line that matches no parameter of any set,
  and lists every `integer` parameter whose name ends in `id` or `ids` that is neither in the file
  nor in its `LeftOut` table, each kind there with its reason (empty today: every such parameter
  has its type): a new id parameter gets a line here or an entry there.
- `title-params.tsv`: `{module path or *}<TAB>{unprefixed parameter name}<TAB>{form}`. The `string`
  or `title` parameter a line names takes a title type of `mediawiki4s-model`, and its docs
  resource entry gives the form as `titleForm`. The form is one of `page` (a `PageTitle`, a
  `FileName` or a `CategoryName`), `file-title` and `category-title` (a file or a category in
  either form, a `FileForm` or a `CategoryForm`, sent as the title with its prefix), `file-name` and
  `category-name` (the same, sent as the name without the prefix) and `text` (a `TitleText`, a title's text without its namespace). A module is a path
  or `*` alone, as in `id-params.tsv`. `sbt generateModules` fails for an unknown form, for a line
  that matches a parameter of another type and for two lines that match one parameter.
  `NameFilesSpec` also fails for a line that matches no parameter of any set, and for a parameter
  of type `title`, or a `string` one named like a title (`TitleLike` there has the names), that is
  neither in the file nor in its `TitleLeftOut` table with the reason (a user, a message name, a
  section's heading), or for an entry of that table that no parameter needs.
- `id-keys.tsv`: `{module path or *}<TAB>{key path}<TAB>{type}`, the response side's table, the
  type one of `id-params.tsv`'s, `Namespace`, a title type (`PageTitle`, `FileTitle`,
  `CategoryTitle`, `FileName`, `CategoryName`, `TitleText`) or a user type (`UserName`, an
  account's name; `Actor`, whoever did something, an account or not): the key a binding's selection
  reads in the answer object it decodes (`parentid`; `merged[].id` for a key of an array's objects) and the kind it
  holds. The generator writes its lines into each set's `docs.json` as the answer keys, and
`NameFilesSpec` fails for a line whose module no set generates; codegen's `IdKeys` refuses a malformed line, an unknown
  kind, a module pattern and two lines that would give one key path its kind by their order, and
  core's test `IdKeyCheck` (run by core and the packs on their own bindings) fails for a selection
  field or a decoder's `DeclaredKey` whose kind (recorded from `query.ValueKind` where it is built) is
  not its key's, for an id-like key (`id`, or a name ending in `id` or `ids`), a title-like or a
  user-like one (a name ending in `title` or `user`) read as a plain value
  that is neither in the file nor in its `LeftOut` table, and for a line that neither reads,
  unless `ReadOutside` lists it as one of a module without a binding. A new id, namespace, title
  or user that a binding reads gets a line here.

### The metadata of an answer

`src/main/resources/bindings/{set}/{module path}.tsv` holds what a binding needs to know of a module's
answer, a line a key, and `sbt generateModules` writes `{Module}Binding.scala` from it
([design](../docs/superpowers/specs/2027-01-02-uniform-bindings-design.md)). There is none yet. Made-up
rows that go through MediaWiki's own code settle most of it, a recording more, and a person the rest:

1. `scripts/binding-rows.sh facts blocks` writes `target/binding-rows/query+blocks.json`: which prop
   values have to be asked for together, the types, whether a key can be missing, its column in the
   database. A new module needs a file of its own for it
   ([docker/README.md](../docker/README.md#made-up-rows-through-mediawikis-code)).
2. `MEDIAWIKI4S_CONTAINER=1 sbt "core/testOnly *ResponseOracleSpec"` records the modules of the oracle
   in `target/response-oracle/`, with the container. A module without a binding has its entry in core's
   test `RecordedModules`.
3. `sbt "recordBinding core query+blocks"` merges the rows and then the recording into the file, or
   makes it. One of the two may be missing, and it says so. It prints how many cells each settled, the
   open ones, the keys that were in no row or not in the recording, and the module's keys beside the
   rows, which the file does not hold, and each key without a line, with the reason. Repeating it
   changes nothing.
4. Settle each cell that begins with `?` from MediaWiki's source: take the mark away, or write another
   value, with the basis `source`. Give each key its `doc`, a `field` and a `group` where they need one,
   and `since` from the release branches, and put the lines in the order that the fields shall have.
5. `scripts/binding-rows.sh check blocks` asks for each field, each group and the default with their own
   prop values only. Where they give what a request for everything gives, it writes `# checked` into the
   file; else it prints what differs. It opens no log parameters, so these are one line of `Json` and
   nothing inside them has a line. After a change of a key, a group, a `prop`, a type or the default
   it has to run again.
6. `sbt generateModules` stops at an open cell, a key without a `doc` and a file that was not checked as
   it is now.

The file begins with its heads, `# {name}: {value}`:

| Head | Holds |
|---|---|
| `rows` | the path of the rows (`query.blocks[]`, `query.querypage.results[]`) |
| `generator` | `true` or `false` |
| `model` | the name of the case class of a row, only for a module without a parameter `prop` |
| `default` | the groups of the binding's `default`, joined by `\|`, where they are not the prop parameter's own |
| `unanswered` | written by the recording: the readers that got no answer with any of the keys, so nothing is known of what they see |
| `one-of {Name}` | a closed list and its values, joined by `, `; the source has to show that there are no others |
| `checked` | the fingerprint that `check` wrote, or `no, {reason}` where the groups can't be checked; such a module is listed with its reason in `UncheckedModulesSpec` too |

Then come the names of the columns and the lines. A merge keeps their order and puts new keys at the
end. An empty column is `-`; `?` is an open cell, and `?PageId` one with a suggestion.

| Column | Holds |
|---|---|
| `key` | the path under the rows: `[]` for an array's elements, `{}` for the values of an object keyed by data (`restrictions.pages[].id`) |
| `group` | the selection, where it is not the prop value's name; `-` for a nested key and in a module without a parameter `prop` |
| `field` | the name in Scala, where it is not the key |
| `prop` | what brings it: `always`, or prop values joined by `\|`, any of which does; parts joined by `&` each bring a share of it, and it is whole with one value of each (`ids\|title&user\|userid`) |
| `type` | a kind of `id-keys.tsv`, `String`, `Long`, `Boolean`, `Instant`, `Json`, `Object` (JSON that is an object), `actor` (a `user` with its flags `anon` and `temp`, which have no lines; `userhidden` has one of its own, for no reader of a user tells it), `one-of:{Name}`, a name of `bindings/shared.tsv`, or `Vector[…]` of one |
| `presence` | `always`, `optional`, `flag` (missing is false; only a `Boolean`) or `none-if-empty` (0 or "" is none; only an id, a name, a text or a time) |
| `since` | the version that first sent it (`1.41`), where that is later than the oldest we support: an older wiki's answer reads as none, a `Boolean` too |
| `column` | the columns of the database that it comes from, joined by `\|`; written by the rows |
| `basis` | of the prop, the type and the presence, `{prop}/{type}/{presence}`: `rows`, `recorded`, `table` (a `*` line of `id-keys.tsv`, for a type) or `source`; `-` for an open one |
| `doc` | what the value means, as a sentence for the library's user, which becomes the scaladoc; no name of PHP code; for a key that comes only with a parameter beside `prop` (`needs` in the note), it names that parameter |
| `note` | why, for the next person who reads the file: what was seen, the place in the source; never in the scaladoc |

**Who settles what.**

- **The rows** settle `prop`, a type that has one kind or no number, and a presence. They settle
  `always` only when all of the row code ran, but for the lines that the module's file names as out of
  reach, the key needs no parameter of the request beside `prop`, and every possible row had it for
  every reader who may ask. A number without a kind is a suggestion, `?Long`, which a recording may confirm.
- **A recording** settles what the rows left open and agrees with, and contradicts the rest. By itself
  it cannot show an `always`, a `none-if-empty` or a kind. `values match: PageId` beside a `Long` says
  that all its values were ids of pages of the small wiki: by chance, or because it is one.
- **A person** settles the rest with the basis `source`, a closed list and a shared type among it: no
  row shows that a list is complete.

No run changes a settled cell. Where the rows or a recording contradict one, the command says so and
ends with status 1, each time: a mistake in the file is corrected by hand, and so is a line whose key
is gone. Where the source is right against the rows (an old row that today's code does not write), the
cell has the basis `source` and the note says `against the rows: presence`. Where the source does give
a second JSON type, `recorded as: integer, string` in the note says that it is known, and
`elements recorded as: integer, string` the same of an array's elements. The rules are in `RowMerge`
and `BindingMerge` and their specs. A wrong one is corrected there, with made-up facts, and not in the
file alone.

Three things stay unseen and are for the review, of the settled cells too
([what they did in six modules](../docs/research/2027-01-02-binding-metadata-recordings.md)):

- a number with a fraction that was whole in every row;
- an id or a name settled as `Long` or `String`, because neither its column nor its key nor a seeded
  value told;
- rows that an older MediaWiki wrote and this one does not: `sha1` of `allimages` and `filearchive` is
  `false` in an old row that was stored without a hash, since PHP's `base_convert` of an empty text
  gives `false`.

**What `BindingCode` makes of it:** a selection (`Fields`) for each group, the `default`, the entry
points, a case class for each object whose keys have lines and an enum for each closed list, in an
object that only the library sees. The public object is written by hand, exports it and adds what is
irregular.

- **Groups.** A key of one prop value is in the group of that name. A key of several, or of every
  answer, needs the name of a group. Without `# default`, the default has the groups that the prop
  parameter's default values bring whole. A selection asks for one value of each part, one that it asks
  for anyway before the first.
- **A module without `prop`** has one case class for the row, `# model`, and no groups.
- **Objects.** A `Json` with lines below it is a case class, `Vector[Json]` with `key[].…` below it a
  vector of them, and `Json` with `key{}.…` a map. Without lines below it the value stays JSON, which
  is right for data of any shape. A nested key has no group, and the prop values of its holder.
- **Null and none.** Where a key may be missing, null is read as missing. An object none of whose keys
  is `always` may come as the empty array that PHP writes for it.
- **Closed lists.** A value that is not in the list fails and is named.
- **Names.** A keyword, a member of every named tuple (`size`) or object, and what is no name need
  another in the column `field`, in a nested object too.

It refuses, with all its reasons at once, a module that is no list and whatever it has no code for:
that binding is written by hand.

### MediaWiki added or changed a parameter

1. When the container's version moved, set `mediawiki` in `snapshots/core/set.json` to it.
   `scripts/mediawiki-container.sh up`, then `MEDIAWIKI4S_CONTAINER=1 sbt "snapshotParamInfo core"`.
   On the same fresh wiki, before anything else writes to it, record which parameters exclude each
   other: `eval "$(scripts/mediawiki-container.sh env)"` (never printed) and
   `MEDIAWIKI4S_CONTAINER=1 sbt "snapshotGroups core"`, which logs in as the container's admin and
   writes `snapshots/core/groups.json`; its probe writes to the wiki, so a second run on the same
   wiki may reach other errors (its `unreached`) while its groups stay the same. Then
   `scripts/mediawiki-container.sh down`. Read `git diff snapshots/`: it is the upstream
   change, the help files' diff included. Read `unpairedHelp`, `droppedExamples` and
   `excludedValues` in the manifest (each entry of `excludedValues` must be a value the recording
   wiki defines for its own tests, such as the container's group `oracle`, never a stock one):
   an example left out because it names an account that is not a placeholder is right, but an
   account name that reached a help file is a bug of `HelpFilter` (in
   `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Help.scala`): fix the filter and
   record again, never the file. A new entry of `unpairedHelp` fails `UnpairedHelpSpec`, and an
   entry it lists that the recording paired fails it as stale: fix the pairing in `Help.scala`, or
   give the entry its reason in the spec's table. A non-empty `droppedKeys` in the manifest means that MediaWiki added a key the snapshot
   does not know (`module:{key}` or `parameter:{key}`): decide in
   `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Snapshot.scala` whether it is kept
   (`ModuleKeys`, `ParameterKeys`) or dropped, and record again. A group of `groups.json` that
   the recording added or changed gets its line in `codegen/src/main/resources/sum-params.tsv`: a
   sum with its cases, or a left-out line with its reason. `SumParamsSpec` holds the table to the
   recording, whole: it fails for a group without a line, a line no group needs, a `php` line for a
   group the probe now finds, and the help's "Cannot be used together with" of a group it does not
   know. The probe's `unreached` must match the spec's `Unreached` exactly: a new one gets its
   class there (why the probe cannot get past it), and one no longer there goes. An exclusion the
   help names that is of a value, not of a parameter (`query+allimages`' `user` with a `filterbots` other than `all`), goes in its
   `ValueConflicts`. Both lists are kept by hand, each line with its reason.
2. `sbt generateModules`. Read the diff of the generated files: an added method breaks nothing; a
   removed or retyped one breaks callers, and the pull request says so.
3. `sbt test`. A compile error in a binding, or a line from `BindingsOracleSpec`, names the
   parameter that changed under a hand-written response side: fix that side.
4. A new module whose name has several words gets a line in `module-names.tsv`; an enumeration
   whose values depend on configuration gets a line in `open-enums.tsv`, and a new id parameter a
   line in `id-params.tsv`, and a new title parameter one in `title-params.tsv` (or an entry of
   `NameFilesSpec`'s `LeftOut` or `TitleLeftOut`). When the generator stops
   because two names collide, its message says which file to change. Regenerate.
5. Commit the snapshot and the generated files together as
   `chore: refresh the paraminfo snapshot and regenerate` (the message `Snapshot refresh` uses), and
   the hand-written fixes after it, in commits of their own.
6. A parameter or value that only a newer MediaWiki has is sent with `param(wireName, value)` until
   the minimum version moves.

### A second snapshot set

Create `snapshots/{set}/set.json` with:

- `source`: `stock-container` for the local container; any other value is a live wiki, whose
  endpoint the crawl takes as an argument;
- `mediawiki` (optional): the version the wiki must report, such as `1.47`;
- `moduleSources`: the `source` values that `paraminfo` reports for the modules to keep
  (`MediaWiki` for core). The code is not always the extension's name: Wikidata's repository
  modules (`wbgetentities`, `wbeditentity`, …) report `WikibaseClient`, which is why the Wikibase
  set lists it;
- `package`: under `ua.org.wikimedia.mediawiki4s`, because the generated classes use the
  package-private `ParamsSupport`;
- `output` and `testOutput`: directories inside the repository, one per set and kind;
- `registry`: the name of the registry object, which must not be a module's class name.
- `enumsAsString` (optional): unprefixed parameter names whose values people define on the wiki
  (tag names, wiki ids, language codes, global group names): the crawl records an enumeration of
  such a name as a plain string, so the snapshot stores none of its values, and its help keeps no
  text of them;
- `excludedExamples` (optional): examples of the help to leave out, as `{path}#{index}` (the
  example's position, from 0, among the examples the crawl reads for the module, before any is
  dropped, as in `droppedExamples`: the stored help file holds only the kept ones, so after a drop
  its positions differ; when the examples of the two help passes do not pair, they are merged one
  per query, the wikitext pass's queries first, then the raw pass's not seen yet, and the index is
  the place in that list), for one the filter would keep but that must not be recorded; an entry that names no example of a module the set keeps fails the recording,
  naming the entry;
- `excludedValues` (optional): wire values the recording wiki defines for its own tests (the core
  container's user group `oracle`): the crawl drops them from every enumeration (its values,
  deprecated and internal values and submodules) and their texts from the help, and the manifest
  lists each drop under `excludedValues` as `{path}:{param}={value}` (the key only when one was
  dropped); `Snapshot.read` refuses a module file that still holds one, naming the file, the
  parameter and the value;
- `docsOutput` (optional): the directory, inside the repository, of the set's `docs.json`, one per
  set, under `api/apidocs/src/main/resources/ua/org/wikimedia/mediawiki4s/apidocs/{set}`; without it no
  docs resource is written.

Then run `sbt "snapshotParamInfo {set} {endpoint}"` (its User-Agent names the project page as
the contact; `MEDIAWIKI4S_USER_AGENT` overrides it), then `sbt generateModules`. The generator and the `generated` job pick the set up without a change; the
`Snapshot refresh` workflow records `core` only.

A set with a `docsOutput` gets its `docs.json`, but `ApiDocs()` reads it, and `apidocsGen` writes
and the specs check its examples, only once the set is registered as a built-in set, in the same
pull request as its first `docs.json`:

1. add its name to `ApiDocs.Sets` (`api/apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/ApiDocs.scala`),
   in the order `ApiDocs()` searches the sets: `WriteExamples` then writes its
   `{Set}Examples.scala` beside the others;
2. put its pack on `apidocs`' test classpath in `build.sbt` (`.dependsOn(core, extWikibase % Test,
   extWikimedia % Test, extWikisource % Test, …)`), so its examples, which build the pack's classes,
   compile;
3. add its `{Set}Examples.all` to `all` in `ExamplesSpec` and to the two lists of every set's
   examples in `ExplainSpec`;
4. add its registry to `Facts.default` of `mwx` (`api/cli`), and its name to the sets of
   `IdKeyCheckSpec` and `SnapshotSpec`;
5. write its `{Set}GeneratedSpec`, a `GeneratedSetBehaviours` with the actions that write: nothing
   else checks the generated classes against the snapshot;
6. run `sbt generateModules` and commit the new examples file with the rest.

### The dump tables

`sbt generateModules` also writes the objects in
`dumps/core/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/tables`, one for each table of the wikis'
database dumps, from `snapshots/tables/` and the `table-*.tsv` files. `snapshots/tables/` is no set
(it has no `set.json`). It holds:

- `sources.tsv`, kept by hand: the schema files of MediaWiki and its extensions, each with its
  repository, commit, path and licence;
- `schemas/{file}.json`: those files as they are at that commit;
- `created/{table}.sql`: each published table's `CREATE TABLE`, without rows;
- `published.tsv`: the published tables, each with the wiki and the run its `CREATE TABLE` is from,
  the name of its job in the run's `dumpstatus.json`, and `current`, or `kept` when the newest runs
  lack it;
- `globalusage-licence.txt`, kept by hand: the notice that GlobalUsage's MIT licence asks for.

Only a maintainer refreshes it, by hand, never from a workflow or CI:

1. In `sources.tsv`, set each commit to the head of its repository's master branch, and the licence
   to the one the repository names there. The crawl refuses a licence that
   `HelpFilter.compatibleLicence` does not take.
2. `sbt snapshotTables`. It reads the schema files from GitHub, then from dumps.wikimedia.org the
   newest complete run of `ukwiki`, `wikidatawiki` and `commonswiki` and the start of each table's
   file, one request after another, with the User-Agent of the other crawls. The site allows an
   address three connections at once (<https://dumps.wikimedia.org/>), so run at most two other
   downloads from it meanwhile. A crawl that fails writes nothing. If it was cut while it wrote
   (a full disk, a killed process), restore `snapshots/tables` from git first, set the commits
   again, and then run it again: running it again alone repairs only the tables still published,
   since the file of a `kept` one is taken as it is, even cut.
3. Read `git diff snapshots/tables`:
   - names: the comments are upstream's text, and no name of a person or an account may be
     committed;
   - licences: a changed one in `sources.tsv`, and whether a notice has to go with the copy;
   - `published.tsv`: a new line is a new table, and a line that turned from `current` to `kept` is
     a table the newest runs lack, which keeps its object. A later run in a line, and another
     `AUTO_INCREMENT` in `created/`, are what every refresh brings;
   - column types: a changed one in `created/`, since the generator does not compare them.
4. `sbt generateModules`. It stops, before it writes anything, until the files below agree with what
   was recorded; the message names the table or column and the file to change. A column type the
   generator does not know is the exception: its message names no file, and the change is in
   `TableRenderer`.
5. Read the diff of the generated objects against
   [what a refresh may change](../docs/compatibility.md#what-a-snapshot-refresh-may-change), and open
   the snapshot, the `table-*.tsv` files and the generated files as one pull request, apart from
   hand-written changes.

What the schema files do not say is in four files of `codegen/src/main/resources/`; the comment at
the head of each gives its fields:

- `table-names.tsv`: the class name of each published table;
- `table-columns.tsv`: a line for each column that needs one: its Scala name where the column's name
  without its prefix does not do; `text` or `bytes`, `boolean`, `namespace` or `expiry`; the column
  whose id it holds; the value that means none (`''` or `0`); a remark for its scaladoc;
- `table-differences.tsv`: each accepted difference between a schema file and the published table
  (`not in production`, `only in production`, `may be null in production`), with its reason;
- `table-reserved-labels.tsv`: the members of every named tuple, which no column may be named as;
  `GeneratedTablesSpec` compares it with `Fields.Reserved` of `core`.

The generation stops when:

- a published table is described by no schema file, or by more than one. A missing schema file gets
  a line in `sources.tsv`; what to do with a table that no schema describes any more is decided
  then;
- a published table has no class name, or a line names a table or a column that is not there;
- a `binary`, `blob`, `string` or `text` column is said to be neither text nor bytes, or a column's
  type is one the generator does not know;
- a line does not suit its column's type, or refers to a column that no schema file has;
- a column of a schema is missing from the published table, only the published table has it, or it
  may be null only in production, and no line of `table-differences.tsv` accepts that, or a line
  accepts a difference that is no longer there. Only the columns' names and whether they may be null
  are compared: not their types, nor their order;
- a column's Scala name is reserved, or is another's too.

### Adding a field to a selection

A response type never uses `Option` to mean "this prop was not requested": a module with selectable
props takes a `Fields` selection, one `Fields` value per prop value, and a field that was not
selected does not compile. Inside a selection a field is plain when the server always sends it for
that prop, `Boolean` for a flag, and `Option` only when the server can omit it for a selected prop.
Which of these applies is decided by reading the module's PHP source in MediaWiki, at the minimum
version, not by a recording, which cannot show an omission; the field's scaladoc gives the reason.
An empty string or 0 that means "none" reads as `None`. The selection's prop value must be one the
module's generated metadata lists, or the binding refuses it.

## Extension packs

`snapshots/` holds five sets: `core` (the stock container), `wikibase` (recorded from
`www.wikidata.org`), `wikimedia` (recorded from `commons.wikimedia.org`), `wikisource`
(recorded from `en.wikisource.org`) and `assessments` (PageAssessments, which Commons does not have,
recorded from `en.wikipedia.org`); the packs `ext-wikibase`, `ext-wikimedia` (from `wikimedia` and
`assessments`) and `ext-wikisource` generate their request sides from the last four. What a set's
`set.json` holds (`moduleSources`, `enumsAsString`, `excludedExamples`, `excludedValues`,
`docsOutput`) is under
[A second snapshot set](#a-second-snapshot-set).

Only a maintainer refreshes a Wikimedia set, by hand, never from a workflow or CI: one wiki at a
time, at least 60 seconds between two crawls. The crawler's User-Agent names the project page as
the contact (`codegen.Main.ProjectAgent`), since the project runs the crawl; a maintainer who wants
their own contact on it sets `MEDIAWIKI4S_USER_AGENT` on the command, never in a file:

```bash
sbt "snapshotParamInfo wikimedia https://commons.wikimedia.org/w/api.php"
sbt generateModules
```

Review `git diff snapshots/` before committing, the help files included: no account name, wiki
id, tag or language code may appear among the recorded values or in the help (add the parameter to
`enumsAsString`, or an example to `excludedExamples`, and record again if one does; an account
name in an example that the filter kept is a bug of `HelpFilter`, fixed there), and a removed value or parameter is a break for callers, which the `compat` job names.
Open the snapshot and the generated files as one pull request, apart from hand-written changes. A snapshot
file is never edited by hand. A pack describes the wiki on the day it was recorded.
