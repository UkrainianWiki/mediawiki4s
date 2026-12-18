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

## MediaWiki versions

`core` supports MediaWiki 1.35 and later. Its generated classes, closed enumerations and required parameters are those of 1.43 (`snapshots/core/`); a wiki of another version may lack some of them. `wiki.site.require` answers only whether a wiki has a module, not whether it takes a parameter or a value: one it lacks comes back as the wiki's warning or refusal. The range rests on the version scan of 18 December 2026, which `scripts/version-scan.sh all` reproduces (its output is not kept in the repository):

- On every minor version from 1.35 to 1.48, the wiki answers each typed read binding's requests as 1.43 does (accepted, or refused for the same reason), within the `iiurlwidth` maximum below. On 1.35, 1.39, 1.43, 1.47 and 1.48 the response oracle read every read binding's fields from what the server sent, and the seeding ran `edit`, `upload`, `delete`, `protect`, `purge`, `revisiondelete` and `block` there.
- Some optional parameters of the writes are newer than 1.35: `delete`'s `deletetalk` (1.38), `undelete`'s `undeletetalk` (1.39), and `edit`'s `returnto`, `returntoquery` and `returntoanchor` (1.41). An older wiki ignores one a caller sets, with a warning (`WikiConfig.onWarning`), and the write succeeds without its effect: the page is deleted and its talk page kept.
- Differences the bindings absorb: `imageinfo` sends an empty `extmetadata` as `[]` on 1.35 (read as an empty map); `logevents` never sends `revid` on 1.35 and 1.39 (the field is an `Option`); 1.47 and 1.48 send keys that no field reads, which are ignored.
- A restriction the bindings do not check: from 1.45 `imageinfo`'s `iiurlwidth` has a maximum of 2560. `ImageInfo` refuses a width below 1 and sends any other unchanged, so one over 2560 is out of range on those wikis (the scan sent 120 and did not measure the answer to a larger width).
- Below 1.35 the bindings break: on 1.32 to 1.34 `compare` has no `prop=timestamp` and `alldeletedrevisions` is refused on 1.32 and 1.33; before 1.32 there are no `rvslots`, `arvslots` and `adrslots`, so revisions' content is not read; 1.27 and 1.28 have no `errorformat`, and 1.27 has no `assertuser`, which the pipeline and the session send with every request.
- W3Techs (<https://w3techs.com/technologies/details/cm-mediawiki/1>) counted at least 76.5% of MediaWiki sites on 1.35 or later on 18 December 2026. It is a lower bound: W3Techs' per-site versions lag the sites' upgrades, and wikis upgrade but do not go back. `docs/version-scan/census.md` has the sources.

## Platforms

Built with the Scala version of `build.sbt`; a consumer needs that minor or a newer one. Java 21 or later. No Scala.js, no Scala Native. MediaWiki 1.35 or later for `core` ("MediaWiki versions" below). The packs' snapshots are of MediaWiki 1.48.0-wmf.8 (2026-12-13); whether a wiki of another version has a module is `wiki.site.require`'s answer.
