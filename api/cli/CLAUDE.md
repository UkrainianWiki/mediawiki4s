# api/cli

`mediawiki4s-cli`, main class `cli.mwx.Main`: the command line `mwx` and the layer it is built on ([README](README.md); decisions and gaps in [DECISIONS.md](DECISIONS.md)). It depends on `core`, `apidocs`, `cache` (`--cache`), the three packs, `tables-csv` and `tables-json` (its output formats) and decline (its options), and is written in direct style on `Wiki[Identity]`.

- **Package `cli`** is the reusable layer, public under the binary rule: `Terminal`, `Masking`, `CtrlC`, `StopSignal`, `ExitStatus`, `UsageError`, `Suggest`, `HelpLayout` and `Completion` (with `Span` and `Shell`). The bots use it too.
- **Package `cli.mwx`** is the tool. All of it is `private[mediawiki4s]`, outside both compatibility gates, but `Main` and `Mwx.run`, the tool as a call, which `smoke/` uses.

`mwx` is a raw API explorer, and so the exception to the rule that a program uses bindings. Its facts are the recorded ones (`Facts.default`), not the wiki's.

## How a line runs

1. `CommandLine` reads the options (`--` flags, by decline; `Options.Tool` lists them). The first other word is the command: an action, `request`, `whoami`, `help`, `examples`, `completion install`, or the hidden `__complete`. With `--unknown` any word without `=` may be an action.
2. `ParamReader` reads the `name=value` words by the `Layout` of `apidocs`; `Replay` reads a query string for `request`. The parameters that the library sets (`ParamReader.SetByTool` and the token) are refused as words and left out of a replay. `maxlag=` sets the configuration.
3. `Run` decides what is sent and printed, and prints only through `Io`: rows, code, help and `whoami` on stdout; counts, resume tokens, findings, a dry run's line, warnings and errors on stderr. Only `Main` prints beside it, when a signal or an error ends the program. `Rows` reads the rows, `Formats` writes them, and `Diagnose` and `Hints` explain an error.

`help` shadows MediaWiki's `action=help`, which only `mwx request` reaches; `help help` with a word lists its parameters.

## Writes

A write is a dry run without `--confirm`. An action that the docs lack is taken for a posted write, so it is one too. `--rows`, `--all` and `--resume` are refused with a write.

## Reads

- A read prints its first answer and a resume token. The token names its read (`ResumeToken.Read`: the endpoint, the account that the wiki reports after the login, the action, the parameters and the row mode), so `--resume` of another read, wiki or account is refused before the read is sent. `-o` and the row limit are no part of it.
- Ctrl-C ends a read after its rows and its token, with 130 (SIGTERM 143). When stdout failed the status is the same, but no token is printed, since it would skip rows that never arrived. The closing count is of the rows that reached stdout.

## Chains

- An action whose words hold a placeholder (`StepTemplate`, `Placeholder`) runs as a chain (`Chain`): stdin's rows fill it, in batches that keep each parameter within the wiki's multi-value limit, its literal values counted (`StepTemplate.capacity`; a request per row for a parameter of one value), each value once (`SentValues`, compact: a value is kept as a number or as its bytes, never as a `String`).
- `CommandLine` splits the line at each `--then` before decline reads the first part (`Command.Chain`); a later step is an action and its words, with no option of its own, and needs a `{field}` (not `{}`) or a bare parameter: `RowSource` gives the keys of the step before's rows (by `apidocs`' answer keys, mapped onto the row mode), `StepTemplate` picks one by `Links.fedBy` (matched by kind) into a `Fill.Linked`, and `Conditions` applies its link's condition.
- The last step's bound paces the chain, so stdin and the steps above it are read only as far as it needs; an exception (`Chain.Ended`) unwinds them. Stdin is never read to its end first.

## Secrets

- A secret comes only from `MWX_{NAME}`, never from the line.
- **No login goes over plain http to a host that is not loopback,** a dry run's login included. Nor does a request that carries a secret and would be sent: a read, or a write with `--confirm`. A dry run's own secrets are not refused, since nothing of the write is sent.
- **The rows, a dry run's request and the trace go through `Redact`:** every row in every format, the trace's parameters and its JSON bodies. The trace shows no header, and of another body only its type and length. A new output goes through `Redact` too.
- **Below a key that `ApiRequest.isSecret` names every scalar is hidden,** at any depth. Two things are shown: in an AuthManager field descriptor (its `type` one of AuthManager's, with a `label`) the scalar values of `type`, `label`, `help`, `optional`, `sensitive` and `skippable`; and, outside a secret key, a `tokentype` that holds a scalar.
- Not through `Redact`: the text of an API error, of a warning and of a refused login, printed as the server sent it ([DECISIONS.md](DECISIONS.md)).
- A resume token holds a secret's name only, and `--print-code` writes `<redacted>`.

`--print-code` writes the typed form where there is one and says on stderr why there is none (`examples` on stdout, above the example's code); `--print-code=raw` always writes the raw one. `whoami` refuses it, and `--check`.

## Tests

- The specs record the streams with `RecordingIo`. `examples` has them too (`cli % "test->test"`), for `MwxReadmeSpec`: it reads every `mwx` line of the README by the tool's own parser and runs offline, with `--check`, those it can (`whoami`, a `--resume` line and the confirmed write are only parsed). So the README's lines change with an option, and none may write a file.
- `MwxEntrySpec` (package `ua.org.wikimedia.caller`) runs `Mwx.run` from outside the library's packages, and `MwxContainerSpec` (`Container`) runs the tool against the disposable wiki.
