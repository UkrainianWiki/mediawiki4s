# api/apidocs

`mediawiki4s-apidocs`, on `core` alone: the API's recorded help, requests written as code, and checks of a request ([README](README.md); decisions and gaps in [DECISIONS.md](DECISIONS.md)). What of it is not promised (a snippet's text, the help's text, the resource's layout, the findings' order) is in [docs/compatibility.md](../../docs/compatibility.md).

It uses core's `ParamsSupport.instant`, which is `private[mediawiki4s]`, as the packs' generated classes do: the artifacts of one version share such members.

## The docs resource

`ApiDocs` reads each set's `docs.json` (`src/main/resources/…/apidocs/{set}/docs.json`) on first use into `ModuleDoc`s and the keys of every answer (`sharedAnswerKeys`, from `id-keys.tsv`'s `*` lines).

- Only `sbt generateModules` writes the resource. This module reads it with ujson and never depends on `codegen`, so the layout is a contract of the two (`DocsReader` and codegen's `DocsResource`).
- An unknown name of a role, an id type, a user type, a title form, an answer key's kind or a group's check, a send of unknown form and a group that names no sum fail the read. An absent `userTypes`, `groups`, `sums`, `answerKeys` or `sharedAnswerKeys` is read as none. An unknown type name of a parameter is `ParamKind.Unknown`.
- A module's `groups` are those MediaWiki checks (`recorded`), then those whose members a sum's case sends together; a member of a sum (`ParamRole.Member`) has no `setter`.
- Which module takes a parameter of a request is decided in one place, `Layout`. `Snippet`, `Query`, `Explain` and `mwx` all go by it.

## Snippets

`Snippet.render` writes a request as one Scala expression over the generated classes, the raw form. With `SnippetOptions.typed` it writes a call of `core`'s typed bindings where there is one, else the raw form; `Snippet.typed` gives that call or a `NotTyped` reason.

- **With `redactSecrets` a secret is written as `"<redacted>"`:** the value of a parameter that `ApiRequest.isSecret` names or the docs mark `sensitive`. `SnippetOptions.Default` and `SnippetOptions(comments)` set it, and the longer forms take it from the caller. Only `WriteExamples` clears it, for the placeholders of MediaWiki's examples.
- **The raw form builds the same request,** with `toRequest`'s post, write and token type, but for a redacted secret, file parts (left out), a name given twice (its last value) and an action that the docs do not know (a plain `ApiRequest` without those flags). A value that a setter would change stays a pair (`.param(…)`): a title or a user name with `_`, an id with leading zeros. A sum's members are written as the one case that sends exactly them (`SumSnippet`); members that no case sends so stay pairs, and a module whose argument sum they are is written raw.
- **The typed form may differ only in** the library's own parameters (`Typed.LibraryParams`), what the binding adds by itself, the order of the prop values and a redacted secret. The packs' requests are never typed.
- **`TypedBindings` is kept by hand,** an entry for each typed binding of `core`: its shape, forms, selections, additions, refused parameters, bounds and read rules. A new binding needs its entry.

`TypedBindingsSpec` checks the table against the bindings by reflection, and by running each entry on a recording backend (`BindingRuns`): it adds exactly its declared additions, and a refused parameter or a value out of a bound fails inside `F` before anything is sent.

## Checks

`Explain.check` gives the `Finding`s of a request against the recorded parameters, each `Refused` or `Warned` as MediaWiki 1.43 to 1.47 does; `Explain.refusals` those that would fail it; `Explain(error, …)` what explains a validation error. It never reads the error's text, and a finding never has a secret's value.

The forms without `Limits` take the bounds of a caller without `apihighlimits`: give `Limits.High` for a bot.

## The examples

`apidocsGen` (`gen/`, unpublished) has `WriteExamples`, which `sbt generateModules` runs after the generator. It writes MediaWiki's own examples as code to `src/test/scala/…/apidocs/generated/`: `{Set}Examples.scala` in the raw form and `CoreTypedExamples.scala` in the typed one. A file whose code did not change is left alone, whatever its layout, and the file of a set no longer written is removed.

The specs compile and run them. What they accept is in tables kept by hand, each line with its reason, and a line that nothing needs fails:

| Spec | What it checks | Table |
|---|---|---|
| `ExamplesSpec` | an example builds its query's parameters, and its action's post, write and token type | `Unreproducible`, empty today |
| `ExplainSpec` | `Explain.check` finds nothing in an example | `Invalid` |
| `TypedExamplesSpec` | a typed example decodes a minimal answer (`MinimalAnswers`) and sends its query, up to the allowed differences | `RawOnly`, the examples of typed modules that stay raw; `Unexercised`, the additions that no example sends |
