# api/cli

`mediawiki4s-cli`, main class `cli.mwx.Main`: the command line `mwx` and the layer it is built on ([README](README.md); decisions and gaps in [DECISIONS.md](DECISIONS.md)). It depends on `core`, `apidocs`, the three packs, `tables-csv` and `tables-json` (its output formats) and decline (its options), and is written in direct style on `Wiki[Identity]`.

- **Package `cli`** is the reusable layer, public under the binary rule: `Terminal`, `Masking`, `CtrlC`, `StopSignal`, `ExitStatus`, `UsageError`, `Suggest`, `HelpLayout` and `Completion`. The bots use it too.
- **Package `cli.mwx`** is the tool. All of it is `private[mediawiki4s]`, outside both compatibility gates, but `Main` and `Mwx.run`, the tool as a call, which `smoke/` uses.

`mwx` is a raw API explorer, and so the exception to the rule that a program uses bindings. Its facts are the recorded ones (`Facts.default`), not the wiki's.

## How a line runs

1. `CommandLine` reads the options (`--` flags, by decline; `Options.Tool` lists them). The first other word is the command: an action, `request`, `whoami`, `help`, `examples`, `completion install`, or the hidden `__complete`. With `--unknown` any word without `=` may be an action.
2. `ParamReader` reads the `name=value` words by the `Layout` of `apidocs`; `Replay` reads a query string for `request`. The parameters that the library sets (`ParamReader.SetByTool` and the token) are refused as words and left out of a replay. `maxlag=` sets the configuration.
3. `Run` decides what is sent and printed, and prints only through `Io`: what was asked for on stdout, all else on stderr. `Rows` reads the rows, `Formats` writes them, and `Diagnose` and `Hints` explain an error.

`help` shadows MediaWiki's `action=help`, which only `mwx request` reaches; `help help` with a word lists its parameters.

## Writes

A write is a dry run without `--confirm`. An action that the docs lack is taken for a posted write, so it is one too. `--rows`, `--all` and `--resume` are refused with a write.

## Reads

- A read prints its first answer and a resume token. The token names its read (`ResumeToken.Read`: the endpoint, the account that the wiki reports after the login, the action, the parameters and the row mode), so `--resume` of another read, wiki or account is refused before the read is sent. `-o` and the row limit are no part of it.
- Ctrl-C ends a read after its rows and its token, with 130 (SIGTERM 143), also when stdout failed. The closing count is of the rows that reached stdout.

## Secrets

- A secret comes only from `MWX_{NAME}`, never from the line.
- No login goes over plain http to a host that is not loopback, nor a request that carries a secret and would be sent. A dry run is not refused.
- **What is printed of a request or an answer goes through `Redact`:** every row in every format, a dry run's request, the trace and its bodies. A new output goes through it too. Below a key that `ApiRequest.isSecret` names every scalar is hidden, at any depth. Two things are shown: the describing keys of an AuthManager field descriptor, and `tokentype` outside a secret key.
- An API error's own text is printed as the server sent it ([DECISIONS.md](DECISIONS.md)).
- A resume token holds a secret's name only, and `--print-code` writes `<redacted>`.

`--print-code` writes the typed form where there is one and says on stderr why there is none; `--print-code=raw` always writes the raw one. `whoami` refuses it, and `--check`.

## Tests

- The specs record the streams with `RecordingIo`. `examples` has them too (`cli % "test->test"`), for `MwxReadmeSpec`: it reads every `mwx` line of the README by the tool's own parser and runs those it can offline, so a changed option needs its line there.
- `MwxEntrySpec` (package `ua.org.wikimedia.caller`) runs `Mwx.run` from outside the library's packages, and `MwxContainerSpec` (`Container`) runs the tool against the disposable wiki.
