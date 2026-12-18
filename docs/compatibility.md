# Compatibility

This page is the policy for the published artifacts: `mediawiki4s-model`, `-core`, `-testkit`, `-cats`, `-zio`, `-pekko`, `-ox`, `-ext-wikibase`, `-ext-wikimedia`, `-apidocs` and `-cli`. `sbt compatCheck` (CI's `compat` job) enforces the binary and TASTy part against the last release.

## Versions

Every artifact of a release has the same version, and a classpath holds them at one version. `private[mediawiki4s]` members are the interface between the artifacts and are not covered by anything below.

## Scheme

The versions follow `early-semver`. Before `1.0.0`, `0.y.z` to `0.y.(z+1)` is binary and TASTy compatible and `0.(y+1).0` may break. From `1.0.0`, only a new major version may break. Before 1.0, breaking changes are expected: a `0.(y+1).0` release makes them whenever they are needed.

## What "typed" promises

A generated `{Module}Params` method sends the wire name and the value form that the set's snapshot documents; it does not promise that the target wiki accepts them (`wiki.site.require` answers that).

A field that was not selected does not exist on the row (it does not compile). A field that is not `Option` is one the server always sends for the request the binding makes, decided from the module's PHP source; an `Option` field is `None` only when the server left the value out for a requested property. Unknown keys are ignored. A selected row has exactly the selected fields.

## What the gates see

MiMa compares class files; TASTy-MiMa compares signatures as the compiler sees them. A named tuple erases to a tuple, so a renamed, added or retyped field of a selected row is invisible to MiMa: TASTy-MiMa reports it, and the compile-time tests fail first.

## What a snapshot refresh may change

In a compatible release a refresh may add a module, a parameter method, an enum case or a known case of an open enum; change scaladoc; or mark something deprecated.

These wait for a breaking version: a removed or renamed module, method or enum case; a setter whose argument type changed (a closed enum that became open included); a parameter that became required. Until then the refresh pull request stays open, and a parameter the snapshot lost stays reachable with `param(wireName, value)`.

## Not promised

- Source compatibility: a new enum case can make a `match` without a default non-exhaustive.
- A new field of a fixed row is a breaking change and is made only in a breaking version; a selection gains new fields without breaking a caller who did not select them.
- What a wiki answers.
- `codegen`, `apidocsGen`, `smoke`, `examples`, the bots under `bots/` and the layout of `snapshots/`.
- In `mediawiki4s-apidocs`: the layout of the docs resource (`docs.json`), the exact text a snippet is written in (a snippet, with `Snippet.Prelude` and the imports its header names, compiles against the generated classes of the same version and builds the same request, with these exceptions: by default (`SnippetOptions.Default`, or any options with `redactSecrets`) the value of a secret or sensitive parameter, one `ApiRequest.isSecret` names or the docs mark `sensitive`, is written as `"<redacted>"`, so the snippet no longer sends it; the request's file parts are left out; a name given more than once keeps its last value; and an action the docs do not know is written as a plain `ApiRequest`, without `toRequest`'s post, write and token type. Its layout and comments may change), the text of the help (it follows the wiki's messages and changes with a snapshot refresh) and the order of the findings.
- In `mediawiki4s-apidocs`, the typed form (`SnippetOptions.typed`, which `mwx --print-code` writes): the promise above is about the raw form. A snippet written as a call of the bindings (`Snippet.typed`) needs a `wiki: Wiki[Identity]` in scope and the bindings its header names, and the request it sends is not the request it was written from: the session's `token` and the library's own parameters (`format`, `formatversion`, `errorformat`, `assert`, `assertuser`, `maxlag`, `continue`) are left out; the binding sends what it adds by itself though the request lacks it (such as `{prefix}limit=max`, its default selection's prop, `{prefix}slots=main` with content, `SiteInfo()`'s `siprop`); and the prop values may go in another order. Which requests have a typed form may change in any release, and `Snippet.NotTyped`, the reasons a request has none, may gain cases, so a `match` on it needs a default case.

## The command-line layer and `mwx`

`mediawiki4s-cli` is published and its Scala API is the package `cli` (`Terminal`, `Masking`, `Span`, `CtrlC`, `StopSignal`, `ExitStatus`, `HelpLayout`, `Suggest`, `Completion`, `Shell`, `UsageError`), under the binary rule above. The package `cli.mwx` is the tool itself, and only two of its definitions are public: `Main` (the main class `cs launch` starts) and `Mwx.run`, which runs a command line on a backend and gives its lines and its `ExitStatus`; their signatures are under the binary rule. Everything else in `cli.mwx` (`Run`, `CommandLine`, `Options`, `Facts`, `Io`, …) is `private[mediawiki4s]`, the program's implementation, which neither gate checks (see "Versions"). The `mwx` command line (its options, words, output formats, exit statuses and the text of its messages, help and resume tokens) is not promised before 1.0 and may change in any release, whether it is started by `Main` or by `Mwx.run`; the same holds for the completion stubs it writes.

## Platforms

Built with the Scala version of `build.sbt`; a consumer needs that minor or a newer one. Java 21 or later. No Scala.js, no Scala Native. MediaWiki 1.43 or later for `core`. The packs' snapshots are of MediaWiki 1.48.0-wmf.8 (2026-12-13); what a wiki of another version accepts is `wiki.site.require`'s answer.
