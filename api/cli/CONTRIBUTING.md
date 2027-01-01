# Changing `mwx`

## The mwx command line

`api/cli/` holds the published command-line layer (package `cli`: terminal, masking, signals, exit
statuses, help layout, suggestions, completion) and `mwx` (package `cli.mwx`), a raw API explorer on
`Wiki[Identity]` in direct style. Where a change goes:

- **A tool option** is a `ToolOption` in `Options.scala`, listed in `Options.Tool` (help and completion
  read that list), read by the parser in `CommandLine.scala` and carried in `Options`; its behaviour
  is in `Run.scala`, or in `Io` and `Main` for one that changes where lines are printed. A parameter is not an option: parameters are the action's words, read by
  `ParamReader` against the recorded docs. Add the option to `CommandLineSpec` and, when it changes
  what is sent or printed, to `RunSpec`.
- **A hint** after an error code is a line of `Hints.Table`; the explanation of a request's own
  mistakes is `Diagnose`, from the docs' findings, not a hint. A secret never appears in a message.
- **A command** (like `whoami`) is a `Command` case in `Invocation.scala`, named in
  `CommandLine.Commands` (the list `Help.root` and `Complete` show), read in
  `CommandLine.commandOf` and run in `Run.dispatch`.
- **What the bots share with it** (`Terminal`, `Masking`, `CtrlC`, `StopSignal`) is in the package
  `cli`; a bot depends on `cli` and never on `cli.mwx`.
- **Visibility:** every definition of `cli.mwx` is `private[mediawiki4s]` but `Main` and `Mwx`
  (`Mwx.run`, the tool as a call, which `smoke/` uses), so the binary gates do not freeze the tool's
  implementation ([docs/compatibility.md](../../docs/compatibility.md)); a new file of the package starts
  its definitions with `private[mediawiki4s]`. Its specs share one recording `RecordingIo` in the
  test sources, which `examples` reaches through `cli % "test->test"`.

Every line of [`mwx`'s README](README.md) that starts with `mwx ` is parsed by `MwxReadmeSpec`
(`examples`), and the Container spec `MwxContainerSpec` runs the tool against the disposable wiki
with the other Container specs. The tool's command line is not promised before 1.0
([docs/compatibility.md](../../docs/compatibility.md)).
