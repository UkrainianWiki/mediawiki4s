# Typed snippets: MediaWiki requests as calls of the bindings

Status: draft for approval.

## Intent

`mediawiki4s-apidocs` writes a request as Scala source over the generated classes (`Snippet.render`): `CategoryMembersParams(…).toRequest`, or `QueryParams.meta.request(… ++ RevisionsParams(…).toParams ++ …)`. That is the raw tier. It is exact, but it is not how the library is meant to be used. A reader copying from the docs, or from `mwx --print-code`, should see the typed tier where one exists: the binding, its field selection and the call that reads it, as code that runs as written:

```scala
wiki.query
  .titles(Seq("Main Page"))
  .prop(Revisions(Revisions.ids ++ Revisions.timestamp ++ Revisions.content))
  .pages
  .all
```

```scala
wiki.pager(CategoryMembers(CategoryMembersParams().title("Category:Physics"))).all
```

The owner asked for this ("having selected too would be good"). The choices made with the owner:
- a typed snippet is **a whole read or write to paste** (not just the binding value);
- the knowledge of which binding stands for which module is **a hand-kept table in `apidocs`**, checked against `core`.

## Goals

- `Snippet` can write a request as a call of the typed bindings of `core`, falling back to today's raw form when no binding expresses the whole request.
- Every MediaWiki example of the `core` set that a binding can express is also written in the typed form (examples as code), compiled, and run against a scripted wiki, which checks what it sends.
- `mwx --print-code` and `mwx examples --print-code` show the typed form where there is one.

## Non-goals

- The packs' bindings (`ext-wikibase`, `ext-wikimedia`). `apidocs` depends on `core` alone; naming the packs' bindings would make it depend on both packs. Their requests stay raw for now (see "Later").
- Reading the response: a snippet ends at the call (`.pages.all`, `.all`, `wiki.call(…)`). It does not show how to read the rows.
- Effect libraries: snippets are written for `Wiki[Identity]` (the direct style the README leads with).

## Anti-goals (a failure even if it works)

- **A typed snippet that sends something other than the request it stands for**, beyond the listed differences below. A reader trusts that pasting it does what the example does.
- **A dropped or changed parameter.** If any parameter of the request has no place in the typed call, the snippet is raw. Never a typed snippet that silently leaves one out or sends another value for it. The library's own parameters are not the reader's and are not counted: `token` (the session fills it), and `format`, `formatversion`, `errorformat`, `assert`, `assertuser` (the pipeline and session set them), as `mwx` treats them.
- **A typed call that cannot read the answer.** "Runs as written" includes decoding the answer: a request whose answer the binding cannot read is raw.
- **A secret in a snippet.** The typed form redacts exactly as the raw form does (`redactSecrets`).
- **Documentation API in `core`.** No binding grows members that exist only for snippets.

## Constraints

- `apidocs` is published and stays on `core` alone. Its main code may name `core`'s bindings and `Fields` values directly.
- Snippet text is not promised (docs/compatibility.md), so the typed form may change between versions.
- The bindings' own behaviour is fixed and is the truth: a typed snippet calls the binding as the library's users would.
- Generated example files are written by `sbt generateModules` and never edited by hand; CI's `generated` job regenerates and fails on any difference.

## Approaches considered

1. **A hand-kept table in `apidocs` (chosen).** One entry per typed binding: its module path, the shape of its call, and its selections as the real `Fields` values. The prop values of a selection come from those values (`Fields.values`), never typed by hand. A spec checks the table against the bindings, so a binding missing from it, or a selection that does not exist, fails the build. `core` does not change.
2. **Each binding declares its own snippet data in `core`.** The data would sit beside the code it describes, but every binding would gain public API for documentation only, guarded by `core`'s compatibility gate.
3. **Discovery by reflection at run time.** No table, but the entry-point shapes (`byUser`, `history`, `Revisions` without `apply()`) cannot be derived that way, and a rename breaks it silently.

## The design

### The table (`apidocs`, package-private)

`TypedBindings`: one entry per typed `core` binding whose module is one a request names (the 27 read bindings and the 9 typed writes). Each entry gives:
- the module path (`query+revisions`, `query+categorymembers`, `parse`, `edit`);
- the binding's name in code (`Revisions`) and the import it needs;
- its shape, which decides the call:
  - **prop**: `.prop(B(…))` on `wiki.query` with a page set or a generator;
  - **list**: `wiki.pager(B(…)).all`;
  - **list and generator**: as list alone, and as `.generator(B(…))` under `wiki.query`;
  - **call**: `wiki.call(B(…))` (`siteinfo`, `paraminfo`, `parse`, `expandtemplates`, `compare`, and the typed writes);
- for a selection binding: its named selections as values (`"ids" -> Revisions.ids`, …), and its `default` where it has one;
- the entry form a request maps to (`B(params)`, `B(fields, params)`, and which one when the module needs a target);
- **what the binding adds by itself**: the parameters it always sends that a request may lack, each with its value or rule (`BindingSupport.sized`'s `{prefix}limit=max`; `{prefix}slots=main` with content; `UserInfo`'s `uiprop=groups|rights|ratelimits`; `SiteInfo`'s fixed `siprop`; the explicit prop value of a default selection, such as `Search`'s `srprop`);
- **what the binding can read**: the conditions on a request's parameters under which its decoder reads the answer (`SiteInfo` needs `siprop` absent or holding `general`; the rows of revisions need `{prefix}slots` absent or holding `main` or `*`); a request outside them is raw.

The table is in `apidocs`' main code, so it compiles against the bindings: a renamed binding or selection fails compilation.

### Mapping a request

`Snippet` decides the typed form from the request's layout (the same ownership rule as today, `Layout`):
- **A query of a page set** (`titles`, `pageids` or `revids`) with prop modules that all have **prop** entries: `wiki.query.titles(Seq(…))` (or `pageIds`, `revIds`), one `.prop(B(…))` per module in request order, `.redirects()` when `redirects` is set, `.pages.all`.
- **A query with a generator** whose module has a **list and generator** entry, with prop modules as above: `wiki.query.generator(G(…)).prop(…)….pages.all`.
- **A query with one list module** (`list=x` alone) of a **list** entry: `wiki.pager(B(…)).all`.
- **A query with `meta=siteinfo`, `meta=userinfo`**, and the actions of **call** entries: `wiki.call(B(…))`.
- **The typed writes**: `wiki.call(Edit(EditParams(…)))` and the like. The request's `token` (every write example carries `token=123ABC`) is not written: the session fetches and fills the token, as for any typed write. This is the one parameter of a request a typed snippet leaves out (see the anti-goals).

A selection is chosen from the module's prop parameter: the smallest set of the entry's selections whose `values` together are exactly the prop values the request sends (`rvprop=ids|timestamp` gives `Revisions.ids ++ Revisions.timestamp`). A request without the prop parameter uses the entry's `default` selection when its values equal the module's recorded defaults (`propDefaults` in the docs); otherwise it is raw.

The module's other parameters go into the binding's params class as today's raw form writes them (`CategoryMembersParams().title(…).namespace(…)`), so they are rendered by the same code.

**Raw fallback**, with a reason: no entry for a module; a request outside what its binding can read; a parameter the request sets to a value the binding would send otherwise (it would be changed); two lists, or a list beside props; a prop value no selection carries; a parameter of the `query` action itself other than the page set, the generator and `redirects`; a parameter the binding refuses (a caller's `{prefix}continue`, `blredirect` in `Backlinks`, `Revisions`' enumeration-only parameters in the prop form, and the rest of CLAUDE.md's "Refused inside `F`" list); a templated parameter; a secret kept as a value (`redactSecrets = false` is only for the raw examples).

### What a typed snippet may send differently

The check runs each typed snippet and compares what it sends with the example's request. These differences are allowed, and only these:
- a parameter the request does not set that the entry declares its binding adds by itself (the table's "what the binding adds"), with the declared value; never a parameter the request sets, which must be sent with its value;
- the prop parameter's value order (the selection's order);
- the library's own parameters (`token` absent under `dryRun`; the fixed ones the pipeline adds), which are not compared;
- the continuation keys the engine or the pager adds after the first request;
- the query engine's split of a page set (only if an example names more titles than one request takes; none does today).

Any other difference fails the spec, naming the example and the parameter. A declared addition that no example uses fails as stale, as `RawOnly` does, unless the spec's `Unexercised` table names it with its reason (an addition no MediaWiki example reaches, such as `SiteInfo()`'s `siprop`, which `TypedBindingsSpec`'s runs prove); that table must match the unused additions exactly, so an addition that falls out of use, or one an example starts to send, fails it.

### API

- `SnippetOptions` gains `typed: Boolean` (its two older `apply` forms give `typed = false`, so today's callers and the raw examples are unchanged). With `typed = true`, `Snippet.render` writes the typed form when there is one, else the raw form.
- `Snippet.typed(request, docs, options): Either[Snippet.NotTyped, String]` gives the typed form or the reason it is raw (`Snippet.NotTyped`, a small enum of the reasons above, each with a one-line `summary`), for callers that want to know.
- The typed form starts with the same `// import` lines as the raw form, for the bindings and params classes it uses, and assumes a `wiki: Wiki[Identity]` in scope (stated in the scaladoc).

### Examples as code

- `apidocsGen`'s `WriteExamples` also writes the `core` set's examples in the typed form, to `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/generated/CoreTypedExamples.scala` (`linguist-generated`): each entry the path, the index, the query, and a function `Wiki[Identity] => Any` that runs the snippet. An example with no typed form is left out of the file (it is in the raw file already).
- A new spec, `TypedExamplesSpec`, runs each entry on a scripted wiki and checks what it sends:
  - a read is answered with a minimal answer that ends the read after one request (`batchcomplete`, no `continue`, an empty list or page set); a call shape whose decoder needs more (`siteinfo`'s `general` and `namespaces`) gets a minimal answer of its own, so the spec also shows that the call decodes;
  - a write runs under `WikiConfig.dryRun` (the guard on anonymous writes does not stop a dry run), so nothing is sent and the request is read from `onDryRun`;
  - the request sent must equal the example's request up to the allowed differences.
- A table in the spec, `RawOnly`, lists each example of a module with an entry that is still raw, with its `Snippet.NotTyped` reason. It fails when stale, as `ExamplesSpec`'s `Unreproducible` does. So the number of typed examples cannot fall silently.

### The table's own check

A spec in `apidocs`' tests (which see `core`'s tests) checks the table against the bindings:
- every binding file of `core` with `Response tier: fixed` or `selected` whose module a request can name has an entry, and no entry names a module without a binding;
- every public `Fields` value of a selection binding is in its entry, or listed in the spec as left out with a reason (a composite such as `recordFields`).

### mwx

- `mwx --print-code` and `mwx examples --print-code` use `typed = true`.
- `--print-code=raw` forces the raw form.
- The README's `mwx` section and `MwxReadmeSpec` follow.

## Calls made in writing this up (the owner may overrule)

- The write examples' `token` is the library's, so typed writes leave it out rather than going raw.
- A binding's own additions are allowed only where the request did not set the parameter, each declared in the table and checked; a value the request set is never changed.
- A typed call must decode the real answer; the table states the conditions per binding, and a request outside them is raw.
- The first version covers `core` only; `mwx --print-code` turns typed by default, with `--print-code=raw` to force the raw form.

## Left to the builder

- The exact names of the table's types, of `Snippet.NotTyped`'s cases and of the generated file's object.
- How the scripted wiki in `TypedExamplesSpec` answers (one shared minimal answer, or one per shape).
- How the comments option (`comments = true`) lays out a typed call; the first sentence of each module's help on its `.prop(…)` or call line is the expected result.
- Whether the table lists selections by reflection-free literal entries (expected) or by a helper that reads an object's `Fields` members; either way it compiles against the bindings.

## Later

- The packs' bindings: a second table in each pack's own module, or `apidocs` depending on the packs.
- Typed snippets for the effect libraries.
- Showing how to read the rows.
