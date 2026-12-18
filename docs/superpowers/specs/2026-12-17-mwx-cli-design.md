# `mwx`: a raw API explorer with troubleshooting tools

**Status:** design, for the owner's approval. Builds on `mediawiki4s-apidocs` (#29), the decision
to use decline ([the architecture design](2026-11-30-api-client-architecture-design.md), "Later
modules") and the measured prototypes
([docs/research/2026-12-01-cli-prototypes-report.md](../../research/2026-12-01-cli-prototypes-report.md)).

## Intent

A command-line tool, `mwx`, published as `mediawiki4s-cli`, for two kinds of user:

- **someone exploring a wiki's API**: what a module offers, what it answers, how to combine a list or
  generator with props, and the Scala that would make the same call;
- **a bot operator testing or troubleshooting a bot**: replay the request the bot made, see exactly
  what went over the wire and what came back, as the bot's own account, and learn why the wiki
  refused it.

Both need the same thing: any module of any recorded set, reachable from a terminal, with the
library's session, retries and pacing, and with every secret kept off the screen.

## Decisions already made (owner)

- API parameters are given by their **wire name**, so one `action=query` combines a page set, a
  generator and several props, as the API sandbox does.
- They are written as **`name=value` words**, and the tool's own options as **`--` flags**: the
  shape of a word, never a list of names, tells the two apart, so no parameter a wiki or a future
  recording adds can collide with an option of the tool, and both may stand anywhere on the line.
- A **published** artifact, `mediawiki4s-cli`.
- Help text comes from the recorded snapshots through `mediawiki4s-apidocs`.
- The oversight bot moves from its hand-written `Options` parser to the same decline layer.
- The approach: the raw explorer with troubleshooting tools first; typed task commands and an
  interactive shell come later, on top of it.
- Before 1.0 the command line (names, flags, output, exit codes) carries no compatibility promise.

## Goals

1. Every action of the three sets (core, wikibase, wikimedia) as a command whose parameters are
   `name=value` words, with help from the recorded text, did-you-mean, exit status 2 for a usage
   error.
2. `mwx request '{query string}'` replays a request given as a query string (copied from a bot's
   log or the sandbox), parsed with `apidocs`' `Query.parse`: the same parameters in the API's
   other spelling.
3. Output as JSON lines, JSON, a table or CSV; paging through continuations to a limit or to the
   end; a stopped read prints a token that resumes it.
4. Troubleshooting:
   - `--trace`: every HTTP exchange on stderr (method, endpoint, parameters with secrets redacted,
     status, time taken, each retry as its own exchange, warnings);
   - `mwx whoami`: the account the credentials log in as, its groups, rights, rate limits and
     whether it has `apihighlimits`;
   - `--explain`: `Explain.check` before sending, printed, the request still sent; `--check`:
     the same without sending; after an error, the explanation of `Explain(error, …)` when it is a
     validation error, else a hint from a short table of common errors (below);
   - `--print-code`: the Scala of the call (`Snippet.render`, secrets redacted), without sending.
5. Login only from the environment (`Credentials.fromEnv`); writes are dry runs unless `--confirm`.
6. Shell completion for bash, zsh and fish, computed by the program at TAB time.
7. The oversight bot's options parsed by the same layer.

## Non-goals (this project)

- Typed task commands (`pages text`, `category members --fields …`).
- An interactive shell or full-screen interface.
- A store, export to DuckDB or Parquet, reports.
- `--live`: facts from the target wiki's own `paraminfo` (a later option; until then the facts are
  the recorded ones, and the tool says so).
- A native binary. It comes right after this project; this project only keeps the way open
  (no reflection, no runtime class loading beyond resources).
- Scala Native, Windows-specific completion.

## Anti-goals (a failure even if it works)

- A secret on the screen, in a trace, in `--print-code`, in an error or in a file the tool writes:
  passwords, tokens, cookies, `Authorization` headers.
- A write sent by accident: without `--confirm` nothing is written, and a write with `--confirm`
  but no credentials is refused (never anonymous).
- Load on a wiki beyond what the library's pacing and `maxlag` allow: `--all` on a large list is
  paced, never parallel.
- A refused finding that stops a request the wiki would have accepted: the facts can be older or
  other than the wiki's, so `--explain` informs and only `--check` stops.

## Approaches considered

1. **Raw explorer with troubleshooting tools** (chosen): commands for every module, replay of a
   query string, trace, whoami, explain, print-code. Fits both users: any module can be explored and
   any request a bot made can be reproduced.
2. **Typed task commands first**: friendlier for common jobs, but only the typed modules (about 30 of
   175) and no replay of a bot's raw request: the weaker fit for troubleshooting.
3. **Interactive shell first**: pleasant for exploring, but larger, and it needs the one-shot
   commands of 1 underneath.

How parameters and the tool's options are told apart:

1. **`name=value` words for parameters, `--` flags for the tool** (chosen): the shape decides,
   anywhere on the line; the words read like the query string.
2. **Position**: tool options before the action, `--{wire}` parameters after it. Robust, but a tool
   option added at the end of a retried command becomes a parameter.
3. **`--{wire}` parameters and a reserved prefix for tool options** (`--mwx-trace`): holds only as
   long as no parameter starts with the prefix; clumsy to type.
   (A first draft gave tool options names no parameter had then, `--output`, `--rows`: rejected as
   fragile, since a recording can add any name.)

## Design

### Projects and packages

- `cli` (`mediawiki4s-cli`, published), depending on `core` and `apidocs`, the three packs (so their
  docs and module paths are available) and decline (core, not decline-effect). Two packages:
  - `cli` — **the command-line layer**, reusable by any tool of the repository: decline helpers,
    help rendering, did-you-mean, exit codes, the environment fallback, the completion callback and
    its shell stubs, and the terminal pieces both `mwx` and the bots need (`Terminal`, `Masking`,
    `CtrlC`, `StopSignal`, moved from `botsCommon`, which then depends on `cli`). Its binary API is
    checked by `compatCheck` like the other artifacts.
  - `cli.mwx` — **the tool**: commands, output, trace, whoami, hints, `Main`. All of it is
    `private[mediawiki4s]` but `Main` and `Mwx.run` (the tool as a call), so the binary gates do
    not freeze the implementation of a command line that carries no promise.
- `mwx` is a raw-API tool: CLAUDE.md's exception to "bindings, not raw calls" applies, and the
  bots' scalafix configuration (no raw requests, no effect polymorphism) does not cover `cli`. It is
  written in the bots' direct style on `Wiki[Identity]`.
- Two sources of facts, both already published: `ApiDocs()` (the `docs.json` resources) for names,
  kinds, values, help and examples, and the generated registries (`ModuleRegistry`,
  `WikibaseRegistry`, `WikimediaRegistry`, merged into one `ModuleSet`) for how a request goes out:
  the request is `ModuleSet.get(action).request(params)`, so `post`, `write` and the token type are
  the same as `{Action}Params.toRequest` gives (the rule `Snippet` already follows). *(My call: the
  reviewer found that `docs.json` has no write, post or token facts; reading the registries needs no
  generated-code change.)*
- **An action none of the sets knows** (`mwx request 'action=foo…'`, an extension elsewhere) goes
  out as a posted write with no token type: a dry run unless `--confirm`, and refused without
  credentials. *(My call: the safe default; a read sent as a dry run costs one `--confirm`.)*

### Command shape

```
mwx {action} [name=value | name]... [--option]...      # one command per action of the three sets
mwx request '{query string}' [--option]...             # replay; `-` reads it from stdin
mwx whoami [--option]...
mwx help [{action} [name=value]...]                     # same as --help after a command
mwx examples {module path}                              # MediaWiki's examples as commands and as Scala
mwx completion install {bash|zsh|fish}                  # writes the stub, prints where
```

For example:

```
mwx query list=categorymembers cmtitle="Category:Example" cmlimit=max --rows 200 -o table
mwx query generator=allpages gapfrom=B prop=revisions rvprop="ids|timestamp|user" --trace
mwx edit title=Sandbox text="test" summary="mwx test" --explain        # a dry run
mwx edit title=Sandbox text="test" summary="mwx test" --confirm
```

- **Words.** The first word that is neither a `--` option nor its value is the command (an action,
  or `request`, `whoami`, `help`, `examples`, `completion`). Every later word that is not a `--`
  option (or its value) is a parameter:
  - `name=value`: split at the first `=` (a value may contain `=`); `name=` sends an empty value;
  - a bare `name`: a boolean parameter set to true (`redirects`, `bot`); a bare word that is not a
    boolean parameter of the selected modules is a usage error with the nearest names;
  - a word starting with `-` is always a tool option, so a value starting with `-` is written as
    `name=-value` (it is inside the word);
  - `--` ends the tool options: every later word is a parameter (for a parameter name that begins
    with `-`, which no recorded module has).
- **Two-phase reading.** The parameters an action accepts depend on its submodules: `query` with
  `list=categorymembers prop=revisions generator=allpages` accepts `cm*`, `rv*` and `gap*` besides its
  own. Phase one reads the selector words (`list`, `prop`, `meta`, `generator`, and any parameter of
  type `submodule`, such as `format` or `wbsetclaim`'s ones) and resolves each value against the docs
  (a value not found: usage error with the nearest names); phase two checks every parameter word
  against exactly those modules (generator parameters with their `g` prefix). Help and completion
  use the same two phases, so help for a line lists exactly the parameters it accepts.
- **decline parses only the tool's `--` options** (a fixed set, the same for every command); the
  parameter words reach the tool as decline's remaining arguments and are read by the tool's own
  reader against the facts.
- **Value kinds** from the parameter facts: a multi-valued parameter takes `a|b` or the name repeated
  (`rvprop=ids rvprop=content`); a single-valued one given twice is a usage error; an enumeration
  completes its values; `limit` accepts `max`; a templated parameter is written by its expanded
  name (`fromtext-main=…`), accepted when it matches a template of a selected module; a parameter of
  type `upload` takes `@{path}` and reads the file (`@@` for a value that starts with `@`). A name
  not in the facts of the selected modules is a usage error with the nearest names, unless
  `--unknown` lets it through (for a newer or other wiki), when `--explain` reports it as unknown.
- **Secrets.** A parameter that is sensitive or a secret by name (`ApiRequest.isSecret`) is never
  accepted on the command line (it would sit in the shell's history): it is read from an
  environment variable `MWX_{NAME}` (upper case), and help says which. `token` parameters are filled
  by the session and never asked for.
- **Replay** (`mwx request '{query string}'`, also `mwx request -` reading it from stdin): the
  parameters the pipeline sets itself (`format`, `formatversion`, `errorformat`, `assert`,
  `assertuser`, `maxlag`, which sets the config instead) and a `token` are dropped, with one line on
  stderr naming them, and the session fills the token; a secret whose value is empty or
  `<redacted>` (as the library's own logs print it) is read from `MWX_{NAME}`; a secret with any other
  value is refused with exit 2, the message naming the parameter and never its value. *(My call:
  replaying a bot's logged write must work, and a password still never comes from the line.)* The
  same rules hold for `name=value` words.
- **Tool options**, accepted anywhere on the line: `--wiki {host or endpoint or alias}` (also
  `MWX_WIKI`), `-o`/`--output jsonl|json|table|csv` (default `jsonl` when stdout is not a terminal,
  `table` when it is), `--rows {n}` or `--all`, `--resume '{token}'`, `--raw`, `--trace` (or
  `--trace=bodies`), `--explain`, `--check`, `--high-limits`, `--print-code`, `--confirm`,
  `--no-login`, `--unknown`, `--help`. They may share a name with a parameter without harm:
  `maxlag=5` is the parameter (it sets `WikiConfig.maxLag`), `--maxlag` does not exist.
- **Which commands reach a wiki:** `help`, `examples`, `--print-code` and `--check` never do (no
  `--wiki` needed; `--check` uses `Limits.Low` unless `--high-limits`); every other command needs
  `--wiki` or `MWX_WIKI`, else exit 2. A dry-run write goes through the library as it is (login and
  token fetch, which are reads), so its trace shows the real sequence up to the write that is not
  sent. *(My call.)* A file of aliases
  (`$XDG_CONFIG_HOME/mwx/wikis`, `alias = endpoint` lines) may name wikis; it never holds a secret,
  and a line that looks like one is refused.

### Output

- **Rows.** When the request names one list module, the rows are the elements of `query.{list}`;
  with a page set or a generator, the rows are the pages of `query.pages`, merged by page id across
  the responses of one batch (up to `batchcomplete`, as the engine's `pages` does) so a page whose
  props span responses is one row; otherwise each response is one row. `--raw` forces one row per
  response, unmerged. *(My call.)*
- **Formats:** `jsonl` (one row per line, as the server sent it), `json` (an array), `table` (the
  scalar fields of the rows as columns, the first 20 fields in the order of the first row, nested
  values as compact JSON, cut to the terminal width), `csv` (the same columns as `table`).
- **Paging.** `wiki.pager` over the `ApiRequest` follows `continue` (and a one-module
  `query-continue`). `--rows n` stops after `n` rows; `--all` reads to the end; neither: the first
  response only (or batch, when pages are merged). When a read stops before the end (row limit,
  Ctrl-C), stderr gets `resume: '{token}'`, which `--resume` takes back. The token is exact: the
  `continue` object of the request whose answer was being read, plus the number of its rows already
  given (`{"continue": {...}, "skip": k}`), so a resume asks that answer again and skips `k`. *(My
  call: the whole `continue` object alone would lose the rest of a response cut by `--rows`.)*
  *(Amended: the token also carries `read`, a digest of the wiki, the account, the action, the
  parameters and the row mode, `{"continue": {...}, "read": "…", "skip": k}`, so a token of another
  read is refused before anything is sent: issue #36.)*
- Errors and diagnostics go to stderr; stdout holds only rows, so `mwx … | jq` works.

### Troubleshooting tools

- **`--trace`.** The tool wraps the sttp backend it gives the `Wiki` in a delegating backend that
  prints each exchange to stderr: `→ POST {endpoint} action=edit title=… text=(812 bytes)
  token=<redacted>` and `← 200 in 412 ms, 2 warnings`. Redaction: every parameter
  `ApiRequest.isSecret` or the docs mark sensitive shows `<redacted>`; cookies and `Authorization`
  are never printed; long values are cut with their length. Because the pipeline sends every attempt
  through the backend, each retry, each `maxlag` refusal and each token repair shows as its own
  exchange with the wait before it. With `--trace=bodies` the response bodies are printed too,
  pretty, cut at 64 KiB. The login exchange is traced like any other, with its secrets redacted.
- **`whoami`.** Logs in from the environment (bot password, OAuth 2 or account) and prints
  `session.UserInfo`: name, id, groups, rights, rate limits, and `apihighlimits` (the multi-value
  limit 50 or 500). Without credentials it says so and prints the anonymous view.
- **`--explain` and `--check`.** Before sending, `Explain.check(request, docs, limits)`, with
  `Limits.High` when the logged-in account has `apihighlimits`, printed one finding per line:
  severity, module path, wire name, summary. `--explain` then sends; `--check` stops, with exit
  status 1 when a finding is refused, else 0.
- **After an error**, always (no option needed): the server's code and text; then
  `Explain(error, request, docs)`'s causes when it is a validation error; else, for a code in the
  hint table, one line of hint:

  | Codes | Hint |
  |---|---|
  | `permissiondenied`, `protectedpage`, `cascadeprotected` | the right or level needed; `mwx whoami` shows what the account has |
  | `assertuserfailed`, `assertbotfailed`, `assertnameduserfailed` | the session is lost or belongs to another account; check the credentials |
  | `badtoken` | the library repaired it once; a repeat means the session changed |
  | `ratelimited`, `maxlag`, `readonly` | refusals the library retries; `--trace` shows the waits |
  | `editconflict` | the page changed since it was read |
  | `missingtitle`, `nosuchrevid`, `nosuchpageid` | the page or revision does not exist (or is hidden from this account) |

  The table is the tool's own text, kept small; an unknown code gets no hint.
- **`--print-code`.** `Snippet.render(request, docs)` with comments, secrets redacted, printed to
  stdout instead of sending.
- **`examples {path}`.** The recorded examples of a module: each as an `mwx` command line and, with
  `--print-code`, as Scala.

### Session, writes and safety

- The `Wiki` is built from `WikiConfig(endpoint)` with `UserAgent.fromEnv`; a Wikimedia host without
  an operator contact gives the library's warning for reads and is refused for writes (as
  `BotConfig` does).
- Credentials only from the environment (`Credentials.fromEnv`); logged in before the first request
  when present, unless `--no-login`. `--wiki` and the credentials are a pair the operator sets; a
  request goes out with the library's `assert` and `assertuser`, so a request answered in another
  session is refused, not silently anonymous.
- A request whose `ApiRequest.write` is set (from the action's facts, `{Action}Params.meta.request`
  semantics) runs with `WikiConfig.dryRun = true` unless `--confirm`: the tool prints the request it
  would send (redacted) and exits 0. With `--confirm` and no credentials it is refused before
  anything is sent.
- Ctrl-C: before a write, quits with 130; during a write, the first Ctrl-C lets it finish and then
  stops (the bots' `CtrlC`), a second quits. A stopped read prints its continuation.
- Exit status: 0 success; 1 an API error or a refused `--check`; 2 a usage error; 3 a transport
  failure or exhausted retries (the outcome of a write unknown, and said so); 130 or 143 on a
  signal.

### Completion

A hidden subcommand `mwx __complete {shell} {index} {words…}` prints candidates: commands; parameter
names of the selected modules as `name=` (the same two-phase rule; `cm<TAB>` gives `cmtitle=`,
`cmtype=`, …); after `name=`, the parameter's values (enumeration values, `max` for a limit, each
value of a multi-valued one after a `|`); after `--`, the tool's options; aliases of `--wiki`. The stubs for bash, zsh and fish are a few lines each calling it; `mwx completion install`
writes the stub to the shell's usual place and prints the line to add if one is needed. On the JVM a
TAB costs a JVM start (about half a second); the native binary of the next project makes it instant.

### The oversight bot

`bots.oversight.Options` is rewritten on the `cli` layer (decline `Opts`, the same help rendering,
did-you-mean and exit status 2), keeping every option's name, meaning and default and its masked
`toString`; `RunSpec`'s option tests and its `OptionsSpec` keep passing with only the usage messages
changed. `botsCommon`'s `Terminal`, `Masking`, `CtrlC` and `StopSignal` move to `cli` (package
`cli`), and the bots import them from there.

### Testing

- Parsing: decline's `Command.parse(args, env)` with a fixed environment for the tool options, and
  the parameter reader on the remaining words: the two-phase rule, every value kind, `=` inside a
  value, bare booleans, `--` and values starting with `-` or `@`, tool options before, between and
  after the words, a parameter named like a tool option (`maxlag=5`, `format=json`), secrets from the
  environment and refused on the line, did-you-mean, exit 2.
- Running: a `Wiki` on `ScriptedBackend` (the kit) for paging, `--rows`/`--all`/`--resume`, the
  formats, dry-run writes, `--confirm`, the hint table and the explanation after an error.
- Trace: the delegating backend over `ScriptedBackend`; a test sends a login, an edit with a token
  and a request with a cookie and asserts that no secret value, cookie or `Authorization` reaches
  the trace.
- Completion: the callback's candidates for a few lines; each stub checked by a shell where the CI
  image has one (bash at least).
- The whole: one `Container` spec running `mwx whoami`, a `query` read and an `edit` without and with
  `--confirm` against the container wiki.
- `DocSnippetsSpec`-style check for the README's `mwx` section (commands shown are parsed by the
  real parser).

### Compatibility and documentation

- `docs/compatibility.md`: `mediawiki4s-cli`'s layer (`cli` package) under the binary rule; the
  command line of `mwx` without a promise before 1.0.
- README: a short `mwx` section (install with coursier: `cs launch ua.org.wikimedia:mediawiki4s-cli_3:{version}`
  until a binary exists, the five troubleshooting tools in one example each).
- CLAUDE.md: the module, the layer, the raw-tool exception, the known gaps (recorded facts, not
  live; JVM start for completion).
- `smoke/`: runs `mwx --help` and `mwx query list=allpages --check` from the published jar (offline).

## Left to the builder

- The exact text of help and of the hints; the table layout details.
- Whether `Masking` moves whole or only what `mwx` needs (it must keep the bots' behaviour).
- The internal shape of the two-phase parse, as long as help, completion and parsing share it.

## Order of work (for the plan)

1. The `cli` layer (decline helpers, help, did-you-mean, exit codes, completion callback and stubs)
   and the move of `Terminal`, `Masking`, `CtrlC`, `StopSignal`.
2. `mwx` commands: two-phase parse, option kinds, secrets from the environment, `request`, `help`,
   `examples`.
3. Running and output: session, paging, formats, continuation, dry-run writes, exit statuses.
4. Troubleshooting: `--trace`, `whoami`, `--explain`/`--check`, error explanation and hints,
   `--print-code`.
5. The oversight bot on the layer.
6. Publication: build, compatibility, README, CLAUDE.md, smoke, Container spec.
