# bots/oversight

The oversight bot (`botsOversight`, package `bots.oversight`, main class `Main`), in direct style on `botsCommon` and `ext-wikimedia` ([the design](../../docs/superpowers/specs/2026-12-12-oversight-bot-design.md), [the plan](../../docs/superpowers/plans/2026-12-12-oversight-bot.md); decisions and gaps in [DECISIONS.md](DECISIONS.md)).

- **The items it plans** are `ItemRef[Id]`, keyed by `ItemKey[Id]`, whose `Kind[Id]` fixes the id's type: `Revision` and `Archive` a `RevisionId`, `Logging` a `LogId`. `Kind.refine` narrows an item of any kind.
- **The packages**, the main code of each using only those before it: `text` (finds and masks the sensitive strings), `site` (the items, the ports, their adapters), `find` (the search), `plan`, `write` (`Applier`, `Verifier`), `run` (one run, from `Options` to `Report`). A new file goes in the package of its job; `oversight` itself has only `Main`, its specs and what the specs share.
- **The engine** (`find`, `plan` and `write`) works over the ports `SiteReader`, `SiteWriter` and `Central`: plain values, a failed read or write thrown. `WikiSiteReader`, `WikiSiteWriter` and `WikiCentral` implement them over the bindings.
- **The command line:** `Run` asks and tells through an `Operator` of typed questions and `RunEvent`s and ends with a `RunResult`; `ConsoleOperator` is the terminal's. `Main` is the only place where a `RunResult` becomes an `ExitCode`.
- **Nothing but masked text reaches the terminal:** `Run` masks titles and previews before the `Operator` gets them, and an error is told through `SafeError`.

## Tests

- The engine's specs run against `FakeSite`, an in-memory wiki that implements the ports.
- `RunSpec` drives `Run` with a scripted `Terminal` and with a recording `Operator` on fakes, and checks that nothing but masked text reaches the terminal.
- `WikiPortsSpec` scripts the adapters with `ScriptedBackend`.
- `OversightContainerSpec` (`Container`, three wikis) stages one attack with the vandal's and the patroller's sessions, runs the bot as `Main` wires it, and reads the result back anonymously.
