# Chaining in `mwx`

## Why

The next step of the opaque-types roadmap ([the opaque-ids design](2026-12-22-opaque-ids-design.md),
"Order"), after [the link graph](2027-01-01-link-graph-design.md): the rows of one `mwx` read feed
the parameters of the next. It is the first working form of what the pipeline API in the library
will do, and the reason the link graph was built.

What the bots need was read from their code ([the use cases](../../research/2027-01-01-chaining-use-cases.md)):
about 37 chains in this repository's bots and apps and 28 in scalawiki's. MediaWiki's generators
already do most first steps in one request (`generator=categorymembers&prop=revisions`, which `mwx`
supports). What they cannot do is the rest:

- values batched into a multi-value parameter, 50 per request (500 with `apihighlimits`), which
  scalawiki's bots split by hand, two of them not at all;
- one request per value, where the parameter takes one (`compare`, a page's history with
  `rvstart` or `rvlimit`, `usercontribs` per user);
- a value changed between the steps: a namespace prefix cut or added, a title through its
  redirects;
- values from outside the API (dumps, CSV caches, values parsed from wikitext), which start about
  a third of scalawiki's chains.

## Goals

- A read of `mwx` can be followed by further read steps on one line, each fed by the rows of the
  step before it.
- A parameter can take its values from the rows on stdin: JSON lines from another `mwx` or from
  `jq`, or plain lines from any tool.
- The link graph chooses the field where one fits, and its conditions are applied.
- Values are batched by the wiki's limit, or sent one per request, without the user asking.
- Memory does not grow with the input (rows stream from step to step, a step holds one batch),
  except for the record of the values a step has sent, which is kept compact.

## Non-goals (for this step)

- Writes at the end of a chain (`patrol`, `revisiondelete`, `edit`): a step that writes is refused.
  The guards a write needs (a dry run that lists every item, grouping by target, a stop signal, a
  report per item) get a design of their own.
- Several wikis in one chain (`globaluserinfo` to each wiki of the account; Commons joined with
  uk.wikipedia).
- `--resume` of a chain, and `--print-code` of a chain.
- A cache per value (the WLX way): a step after joins ("After joins: a cache per value"); this
  step has only `--cache`, answers kept whole for a time.
- The pipeline API in the library, and a saved description of a chain.
- Steps that are not the API (parsing, dumps, replicas): later ("Later: steps that are not the
  API"); this step only keeps a step free of the API request.
- Joining the rows of earlier steps to the last step's rows: the next step ("Next: joins").

## Anti-goals

- **A value sent where it means something else.** A field of another wiki (`Links.OtherWiki`), a
  field of the wrong kind, or a title in a parameter of another namespace must never be sent
  quietly.
- **A request over the wiki's limit,** or a list of values silently cut.
- **Wikitext taken as a placeholder:** `text={{Cite web|title=x}}` must be sent as written.

## Approaches

The ways considered, with the owner's choice.

- **A. Pipes between commands:** the second `mwx` reads the first one's rows on stdin, and a value
  names the field (`revids={revid}`). It takes anything between (`jq`, a dump, a CSV), but the
  second command does not know the first one's module, so it cannot choose the field or apply a
  condition.
- **B. Steps on one command line** (`--then`): `mwx` knows each step's module, so `Links` chooses
  the field and its conditions are applied, but nothing can come from outside the API.
- **C. B, with A's stdin (chosen by the owner).** `--then` is the engine; a parameter may also take
  its values from stdin. The stdin half is small, and without it a third of the chains found would
  be left out.

The owner's other decisions:

- **Reads only in this step** (the owner, 2027-01-01), writes next.
- **The placeholder is `{name}`** (the owner), chosen over `-name`, `@-`, `%name`, `<`, `$` and an
  option, since `-` reads as "left out".
- **Joins are the next step, behind an option,** not the default.
- **Memory** (the owner): the compact record of values sent now; a record that spills to disk
  (sorted files, as an external sort) comes with the dumps step, where inputs of a dump's size
  arrive.
- **Caching in two kinds** (the owner): `--cache` in this step, with `api/cache`'s `AnswerCache`;
  a cache per value after joins, where `api/cache` is an option for where it lives.

## The design

### How a chain is written

```sh
# the link graph chooses the field
mwx query list=recentchanges rctype=edit --then query prop=revisions rvprop=content revids

# a field named, and a prefix added inside the value
mwx query list=allimages --then query prop=imageinfo titles=File:{name}

# from stdin: JSON lines of another tool, or plain lines with {}
mwx query list=recentchanges -o jsonl | jq -c 'select(.minor)' | mwx query prop=info revids={revid}
cut -f2 pages.tsv | mwx query prop=info titles={}
```

- **`--then`** starts the next step: an action and its words, as after `mwx` itself. A step's words
  are read by the same `ParamReader` and `Layout` as a single read's, and the options before the
  first `--then` (`--wiki`, `-o`, `--rows`, `--trace`, …) are the chain's. A step has no options of
  its own.
- **A placeholder** is `{}` (the whole row, for plain lines) or `{field}`, where `field` is a key
  path of the row as `id-keys.tsv` writes one (`revid`, `merged[].id`, `ns`). It may stand inside a
  value (`titles=File:{name}`), and several may stand in one step; each takes its value from the
  same row.
- **Which parameters hold a placeholder** (the owner took my pick): every parameter but those of
  free text, paraminfo's types `text`, `raw` and `password` (page text, code, JSON, secrets),
  whose braces are always sent as written; `--unknown` words hold them too. A field's name starts
  with a letter, so `srsearch=insource:/a{2}/` is sent as written. A line whose first step has a
  placeholder while stdin is a terminal is refused, so a placeholder typed by mistake never waits
  on stdin.
- **Braces in a run of two or more are literal** (`{{Cite web}}`, `{{{1}}}`), so wikitext is sent
  as written; `\{` is a literal single brace.
- **A bare parameter** after `--then` (`revids`, without `=`) takes its value from the step
  before by the link graph: `Links.fedBy(module, parameter)` over the fields of the step before's
  module and the shared keys. One field gives the value; none or several refuse the line, naming
  the candidates and the `{field}` to write instead. A boolean parameter is not bare this way: a
  word without `=` is still a flag there.
- **Which field a bare parameter takes, when several could** (my call): the shared keys
  (`revid`, `parentid`, `lastrevid`, `pageid`, …) are candidates for every module, so after
  `list=recentchanges` a bare `revids` has `revid`, `parentid`, `lastrevid` and `old_revid`. The
  field named like the parameter wins (`revid` for `revids`, `pageid` for `pageids`, `title` for
  `titles`, the module's prefix left out); without one, a single key of the module's own; else
  the line is refused with the candidates.
- **Paths and many values in a row** (my call): a path is read in the row as `mwx` prints it, so
  the builder maps a link's path onto the row mode (a `prop=revisions` row holds `revisions[].revid`).
  A path through an array gives each of its values, as if each were a row. In a step with several
  placeholders at most one may give many values, the others repeated beside each; two that give
  many are refused.
- **The first step** may have placeholders too: its rows then come from stdin. A later step's come
  from the step before. A line whose first step has none and that reads nothing from stdin is a
  plain read, as today.

### What a step sends

- **Batched:** when every placeholder of a step is in a multi-value parameter, the rows' values are
  joined by `|`, at most the session's limit per request (`session.UserInfo.multiValueLimit`: 50,
  or 500 with `apihighlimits`), and each batch is one read.
- **One per row:** when a placeholder is in a single-value parameter, each row is one read.
- **Once:** a value already sent in the step is not sent again; a row whose values were all sent
  is skipped. The record of values sent is compact (the owner took option A): ids in one array of
  longs used as a hash table (12–16 bytes each), other values as UTF-8 bytes in one buffer with
  an array of where each starts (their length and 8–12 bytes). A value counts as sent only when
  the whole of it matches, never by its hash alone. Ten million ids take about 130 MB, ten million
  titles about 400 MB, against about 1 GB each in an ordinary set.
- **Paced by the last step** (the owner took my pick): the last step's bound sets how far the
  whole chain reads, with a single read's defaults. Without `--rows` or `--all` the chain stops
  once the last step has printed its first answer; with `--rows N`, after N rows; with `--all`,
  every step is read to its end. An earlier step, and stdin, is read (its continuation followed)
  only as far as the next step needs rows, so `list=allpages --then …` does not read the whole
  wiki for one answer. A chain stopped before its end says so on stderr, with `--all` as the way
  to all of it. A step's own `*limit` is its page size, as today.
- **As rows arrive:** a step starts as soon as it has a full batch (or a row, one per row), so a
  pipe does not wait for the whole step before it. A batch is sent short at the end of its input.
- **The link's conditions,** for a bare parameter: a title reaches a file's or a category's
  parameter only in that namespace, the row's `ns` telling (a row without `ns` is refused for it,
  naming the field); a prefix is cut or added as the condition says (`WithoutPrefix`,
  `WithPrefix`, `FileNamespaceWithoutPrefix`, `CategoryNamespaceWithoutPrefix`), with the
  canonical prefixes, which every wiki takes. A `RequestNamespace` link (a text form like
  `apfrom`, whose namespace is another parameter) is not taken by a bare parameter in this step,
  since the docs do not pair the two: the line is refused, asking for a named `{field}` (my
  call). A row a condition leaves out is counted on stderr, never sent.
- **A named field** (`{field}`) is sent as the row holds it: the user chose it, and writes the
  prefix in the value where one is needed. A row without the field stops the chain, naming the
  row's number and the field, since a silent skip would lose values.

### What is printed

- The last step's rows on stdout, in the chain's `-o` format, through `Redact` as every row is.
- On stderr, for each step: its count of requests and rows, and the rows a condition left out.
- `--trace` traces every request; `--check` checks each step, a placeholder taken as a value of its
  parameter's kind, and sends nothing; `--explain` prints those findings before each step's first
  request, and sends it.

### What is refused

Before anything is sent, with status 2, as a usage error:

- a step whose action writes (`Writes`' rule: a posted write, or an action the docs lack);
- `--resume` and `--print-code` with `--then`, or with a placeholder;
- a bare parameter with no field or several fields that feed it, naming them;
- a `{field}` that no field of the step before can hold by its kind, when the step before is an
  `mwx` step whose answer keys are known (`answerKeys`, `sharedAnswerKeys`): say, a `{title}` into
  `revids`; a field the docs do not name (a raw row's) is taken on trust;
- a field of another wiki (`Links.OtherWiki`) into any parameter.

### Errors and signals

- A failed request stops the chain: the error as today (`Diagnose`, `Hints`), then the step, and
  the values of its batch or row (never a secret's; values are ids and titles, and go through
  `Redact`'s rule for keys), and the status of the failure.
- A row of stdin that is not JSON, for a `{field}`, stops the chain with its line number; `{}` takes
  any line, blank lines left out.
- Ctrl-C and a failed stdout end the chain as they end a read: the rows printed, no token, 130
  (143) or 1.

### Kept answers: `--cache`

- `--cache={folder}` keeps the chain's answers with `api/cache`'s `AnswerCache`, for the time of
  `--cache-age` (`1d`, `12h`; the option is refused without it), over the blocking backend `mwx`
  already uses. A chain run again within that time on the same input asks nothing anew, since its
  batches come out the same.
- It keeps what `AnswerCache` keeps and nothing else (no write, no login, nothing with a token or a
  password; an account's answer for that account only), in files only their owner can read.
- It works for a single read too, a chain's first step being one.
- What it does not do: reuse anything when the step before changed. One new row shifts every batch
  after it, so the keys are new. That is the per-value cache's work (below).

### Where it goes

- **First, the missing answer keys** (the owner took my pick), in a pull request of its own, as
  the rule for generated code asks: lines in `codegen/src/main/resources/id-keys.tsv` for the
  list modules whose rows name a page or a file without a key today (at least `allpages`,
  `categorymembers`, `allimages` and `embeddedin`; the builder lists the rest from the
  snapshots), with the regenerated `docs.json` files and `NameFilesSpec`. Without them a bare
  `titles` after the most common first steps finds no field, and a `{title}` is not checked.

- `api/cli`: `CommandLine` reads `--then`; a `Chain` in `cli.mwx` holds the steps and their
  placeholders; `Run` runs it over `Rows.read`, one step after another, a step fed as rows arrive.
  The placeholder's syntax is parsed in one place and used by `ParamReader` for every step.
- `api/apidocs`: nothing new but what a chain asks of `Links`; a helper that applies a condition to
  a row's value, if the builder puts it there (a condition is the link graph's fact, the row is
  `mwx`'s).
- `build.sbt`: `cli` depends on `cache` for `--cache`.
- Docs: `api/cli/README.md` (a section with the examples above), `api/cli/CLAUDE.md` ("How a line
  runs", a chain's steps), `api/cli/DECISIONS.md` (the gaps: writes, wikis, resume, joins, the
  cache per value).

### Next: joins

Behind an option, `--join`, and not the default, since it widens the rows and changes what a
script sees (the owner). Each row of the last step then also carries the fields of the rows that
fed it:

- **The key is the link:** the field that fed the parameter comes back in the answer (a revision's
  `revid`, a page's `pageid` or `title`), so the rows are matched without being told how.
- **Titles through `normalized` and `redirects`:** the wiki answers for a title as it normalised it
  and, with `redirects`, for the target; the join follows both maps.
- **One row to many:** `usercontribs` of one user gives many rows; the fed row's fields repeat on
  each.
- **A missing value** (`missing`, `invalid`) keeps its fed row, the answer's fields empty.
- **Clashing names** are named by their step's module (`recentchanges.title`).
- **One request per row** is matched by the request itself.

This step keeps, for the request being read, which rows fed it (it needs that for a failed
batch's values), in a form a join can use, and drops it once the request has been read.

### After joins: a cache per value

The WLX runs' way (`ImageDbProvider`, `MonumentDbProvider` in scalawiki): the cheap first step is
asked anew each time, and a later step sends only the values it has not kept.

- Each step's answer is split by the value it answers for (the record joins need) and kept under
  that value; a run sends only the new values and gives the kept rows with the answered ones.
- How long a kept answer holds goes by the value's kind: a revision id names what does not
  change, a page id or a title changes with each edit and keeps a time bound.
- **Hidden text:** a revision's text or summary can be hidden or suppressed after it was kept, and
  a cache kept for good would go on showing it. So revision text keeps a time bound too, and the
  files are their owner's only.
- **Where it lives** is that step's decision, between two options: in `mwx`, over `Chain`'s record
  of values; or in `api/cache` beside `AnswerCache` (the owner named it as an option), as a keeper
  of answers by value that the pipeline API and the bots could use too (the metrics bot keeps its
  own files today).

### Later: steps that are not the API

A step is rows in and rows out, with the kinds of its fields; nothing in it is tied to an API
request, so other kinds of step can come later (the owner, 2027-01-01). In this order:

1. **Parsing:** page text in (from `rvprop=content` or a dump), templates and their parameters,
   links and categories out, by `wikitext-core` without a wiki. About a third of scalawiki's
   chains start from values parsed from wikitext, the WLX monument lists among them. Its fields'
   kinds (a link's target a title, a user link a user) go to the link graph.
2. **Dumps:** the SQL tables, page texts, the category graph, Wikidata items and page views in.
   Their columns are generated and typed (the dump tables' title columns), so their kinds can be
   recorded as the answer keys are. Inputs of this size need the record of values sent to spill
   to disk past a size (option B), which the cache per value can share.
3. **Replicas:** the same tables queried live, and a tool's own database (`database`) as an
   output; Toolforge only, with its credentials under the rules for secrets.

Files are an output already: the formats of `tables`. These steps belong first in the pipeline
API; `mwx`, an API explorer, would take them as one of its front ends, perhaps as optional
modules, rather than depend on the parser, the dumps and JDBC itself.

## Left to the builder

- The names of `Chain` and its parts, and where the placeholder's parser lives.
- How a step's reads overlap with the step before's (in order, one at a time, is enough: the wiki
  is asked one request at a time, as today).
- The counts' wording on stderr, and the help's lines for `--then` and the placeholders.
- How many pull requests after the answer keys' one: one, or two (stdin and placeholders, then
  `--then`).
