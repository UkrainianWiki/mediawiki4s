# api/core

`core`: `Wiki`, the request pipeline, the session, the query engine, the generated request classes, the bindings and the models, over any effect `F[_]` through the sttp `Backend[F]` and an `ApiRuntime[F]`. It depends on `model`, sttp client4 and upickle. Wherever upickle reads or writes an id, a namespace, a title or a user name of `model` (a `macroR` reader included), it needs `import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given`.

The scaladoc of each class has its details and its traps: read it before you use or change the class. This file has how the parts fit together and the rules that hold for all of them.

## Layering

1. **Pipeline** (`api/Pipeline.scala`): every request of a `Wiki` goes through its one `Pipeline[F]`, which adds the fixed parameters (`format`, `formatversion`, `errorformat`, `maxlag`; a binding never sets them), holds the cookies and the bearer token, retries and paces. A request with a body is never redirected: a 3xx answer fails, and the body is not sent again. A request that carries any parameter that can hold a secret (`ApiRequest.isSecret`: a name that contains `token` or `password`, or is `retype`) is a POST, so a password is never in a URL, and `ApiRequest.toString` shows the value as `<redacted>`. A write is retried only when the server refused it outright (`maxlag`, `readonly`, `ratelimited`, HTTP 429, a connect failure), never after a lost answer. Writes go out one at a time in the wiki's write slot, `writeInterval` apart; reads are not held up. With `WikiConfig.dryRun` a write is not sent, and its answer is a marker (`ApiResponse.isDryRun`). A failure that an interrupt caused, or, on a runtime that cancels by interrupt (`ApiRuntime.cancelsByInterrupt`), any failure while the thread's interrupt flag is set, is never retried and never shared by the `TokenWallet` with other callers: the caller is being cancelled.

2. **Runtime** (`api/ApiRuntime.scala`): time, cells, permits and a stack-safe loop, so retry and continuation are written once for every `F`. `core` has it for `Identity` and `Future`, `cats` and `zio` for theirs. Only `Identity` cancels by interrupting a thread (`cancelsByInterrupt`).

3. **Session** (`session/SessionCore.scala`): the only caller of `Pipeline.run`.
   - While credentials are set every request carries `assert`, and while a user is stored `assertuser`, so a request in another account's session is refused, a write without a token too.
   - It fills in the token of the type a request names (`ApiRequest.token`). The `TokenWallet` gives a token only to requests of the session generation it was fetched in.
   - It repairs a `badtoken` once and a failed assertion once; a write is never sent twice except by these repairs and by the pipeline's retries of an outright refusal, and a lost answer is never sent again.
   - A request is bound to the account it was issued under: a repaired or restarted attempt goes out only as that account, otherwise it fails and nothing more is sent.
   - A write issued while no credentials are set fails in `F` before anything is sent, unless `WikiConfig.anonymousWrites` is set, so missing credentials never turn into anonymous edits.
   - Only a bot password is logged in again after a lost session. The responder of `clientLogin` runs inside the login, so it must not log in, log out or wait for a request of the same `Wiki`.

4. **Pager** (`api/Pager.scala`): the only continuation loop. The whole `continue` object of an answer is the position, and no key of it is ever named. What a `Wiki`'s pager hands out holds `mediawiki4s-wiki` too (`WikiMark`), the API address, which is never sent: another wiki refuses it inside `F`, before a request; one without the key is taken unchecked. So a new pager of a `Wiki` is made by `Wiki.ownPager`, not `Pager.fromStep`. A position that does not advance fails with `DecodeError`. Without `continue`, the older `query-continue` of one module is followed (`ApiResponse.next`).

5. **Wiki** (`Wiki.scala`): a closed class; a module is a value that `call`, `pager` or `query` runs, never a new method. Constructing one sends nothing. Errors are `WikiError`s, whose one open case is `ModuleError`, a binding's own errors. A module the wiki lacks is `modules.ModuleUnavailable`: from an action's error by `fromError`, for a `meta=` or `list=` module by `check`, which reads the values of an `unrecognizedvalues` warning; the warning's text is never parsed.

6. **Generated request sides** (`modules/generated/`): a `{Module}Params` for each module of `snapshots/core/` that is neither internal nor a format, and `ModuleRegistry` with all of them, written by `sbt generateModules` and never edited by hand. Tables of `codegen` give a parameter its type: `id-params.tsv` an id, `title-params.tsv` a title, `open-enums.tsv` an enumeration that also takes a string; a namespace and a user are typed by the snapshot. There is no overload with the bare `Long` or `String`. `param(wireName, value)` sends what the snapshot lacks. `toRequest` sets `post`, `write` and the token type from the metadata (`ModuleMeta.request`); a token parameter that is not named exactly `token` is the caller's to fill. How setters are named and typed is in the scaladoc of codegen's `ScalaParam`.

7. **Bindings** (`modules/`): one hand-written file per typed module: `export generated.{Module}Params`, then an object named after the module with the response side, whose scaladoc starts with its `Response tier:` (`fixed` or `selected`).
   - `BindingSupport.scala` holds what they share, for the packs too: use it, never a copy. A parameter's name comes from `{Module}Params.meta`, never from a literal.
   - An answer's user is a `user.UserTarget.Actor` (`BindingSupport.actorByFlags` where the server sends flags), an account's name a `UserName`, a title a `PageTitle`, `FileTitle` or `CategoryName`, its text without the namespace a `TitleText`; the entry points take the same types and no `String`, and one that names a file or a category takes either form (`title.FileForm[A]`, `CategoryForm[A]`).
   - A check that refuses does so inside `F`, before anything is sent. Refused are:
     - a caller's `{prefix}continue` in the prop form (the engine continues it);
     - a selection that needs a prop value the module's metadata lacks, unless the params name that value in their own prop;
     - the enumeration-only parameters (`rvlimit`, `rvdir`, …) in `Revisions`' prop form;
     - a thumbnail width or height of `ImageInfo` that is not a whole number of at least 1;
     - `blredirect` in `Backlinks.apply` (`throughRedirects` sends it), `onlypst` in `Parse`, `slots` in `Compare`;
     - `Upload` params with a file part, `async` or `checkstatus`, or without a `filename`, and `stash` but for a chunk;
     - in `RevisionDelete.archived` and `oldFiles` an instant that is not a whole second.
   - An answer that would mislead fails instead: a `Compare` side whose text cannot be loaded is `CompareError.IncompleteDiff`, never an empty `body`.
   - What the server leaves out, limits or sends in an odd form is in the scaladoc of each binding and of its fields.

8. **Query engine** (`query/`): `wiki.query` gives an immutable `QueryBuilder`: a page set (`titles`, `pageIds`, `revIds` or `generator`), then `.prop(module)` for each module, the same one twice not compiling. `FlagshipSpec` has the whole call.
   - `pages` gives complete pages, at `batchcomplete`; `fragments` what each answer holds, unmerged, in a type of its own, so that code for complete pages does not compile on it; `batches` complete batches with their `TitleMap`.
   - A page's answers are merged as JSON, and a found page's row is decoded once from all of them.
   - An explicit page set is split by the multi-value limit (50, or 500 with `apihighlimits`) and by a module's `pageLimit`; a page reached from two chunks comes twice.
   - A continuation is a complete resume token, also on another `Wiki` of the same address: the server's keys, `mediawiki4s-wiki` and `mediawiki4s-batch`; the last two are never sent. One taken by `fragments` inside a batch is marked `/partial`, and `pages` and `batches` refuse it inside `F`.
   - A row is a named tuple of the selected `Fields`; a field not selected does not compile. Absent data is `Option` or `false`, never `""` or `0`.
   - The slice row (`Fields.decodeSlice`) is that of a fragment, or of a page that is not here but known to the wiki: every field an `Option`, `None` when the answer did not carry it.
   - A decoder that fails does so inside `F` with `DecodeError`, which names the prop and the page.
   - A requested module the wiki lacks fails the step with `ModuleUnavailable`, a generator too.

9. **Convenience** (`SiteOps.scala`, `PageOps.scala`): of `wiki.site`, `info` with `titleCodec`, and each of `temporaryNames`, `markupWords`, `linkRules`, `fileRules` and `specialPages`, is asked by itself on first use and kept for the life of the `Wiki`; a failed fetch is not kept. `numbers` changes all the time and is asked for at each call. `wiki.pages` has the reads and `save`, `edit`, `addSection` and `upload`. `save` and `edit` read and save inside one write slot, guarded by the revision they read, so an edit made since is never overwritten: the wiki merges the two or refuses with `EditError.Conflict`. The function given to `edit` runs in the slot, so it must not write to the same `Wiki` and wait for that write. The other writes (`Move`, `Delete`, `Undelete`, `Protect`, `Purge`, `Block`, `RevisionDelete`) are bindings only.

10. The shared model: [model/CLAUDE.md](../../model/CLAUDE.md).

11. **Models** (`model/`): upickle readers of the fixed rows and the results of the writes. The rows of a selection and the fields of a page are read through `Fields`, not here.

The design is in [the architecture design](../../docs/superpowers/specs/2026-11-30-api-client-architecture-design.md) and [its addendum on other sources](../../docs/superpowers/specs/2026-11-30-sources-and-object-layer-addendum.md). A change to a signature in the design's "Cross-project contract" updates the design in the same commit.

## Adding a New API Action

1. Confirm that the module is in `snapshots/core/modules/` (`{path}.json`, such as `query+links.json`), or refresh the snapshot ([CONTRIBUTING.md](../../codegen/CONTRIBUTING.md#generated-code)); its request side, `generated.{Module}Params`, then exists.
2. When the snapshot or a name file (`codegen/src/main/resources/*.tsv`) changed, run `sbt generateModules`; the input change with the generated files is a pull request of its own ([CLAUDE.md](../../CLAUDE.md#pull-requests), "Pull requests"). A new title parameter needs a line of `title-params.tsv`, a new id parameter one of `id-params.tsv` (`NameFilesSpec`).
3. Write the response side in `modules/{Module}.scala`, with a model under `model/` when the rows need one, sanitised fixtures, a scripted spec, a line in `BindingsOracleSpec` and an entry of `apidocs`' `TypedBindings` (`TypedBindingsSpec` requires it). A selection's id, namespace, title or user field needs a line of `codegen/src/main/resources/id-keys.tsv` (`IdKeyCheck`); one that a decoder or a model reads by hand is a `DeclaredKey`, a `private[mediawiki4s]` member of the binding object, or of the model's `keys`, which the binding declares at their place (`PageLink.keys`, `_.at("links[]")`).
4. Add the binding to the hand-kept tables that the specs compare: `Tiers` and `forms` of `BindingStyleSpec`; its units in the response oracle's `OracleModules`, with its line in `OracleCoverageSpec`, which fails until every typed read binding is covered and each selection's fields are claimed (an entry in `RecordedModules` goes); `RawOnly` of `apidocs`' `TypedExamplesSpec` for MediaWiki's examples of the module that stay raw; and the lists of selection bindings in [api/DECISIONS.md](../DECISIONS.md). The new entry of `TypedBindings` changes the generated `CoreTypedExamples.scala`, so run `sbt generateModules`. Run the response oracle with the container up for a read binding ([CONTRIBUTING.md](../../CONTRIBUTING.md#tests-that-write)).
5. Run `sbt coverageReport` and commit `docs/coverage.md` in its own commit of the binding's pull request.

A module of an extension belongs to a pack: its set of `snapshots/` is recorded by hand ([CONTRIBUTING.md](../../codegen/CONTRIBUTING.md#extension-packs)), and its binding goes in the pack's package. No change to `Wiki` or `QueryBuilder`, no stream code and no hand-written parameter class.

The entry points of a binding have one shape, overloads and never default arguments:

| Binding | Entry points |
|---|---|
| a fixed row | `{Module}()`, `{Module}(params)` |
| a selection | `{Module}()`, `{Module}(fields)`, `{Module}(fields, params)` |
| keyed by a value | the key first: `byNames(names, fields)`, `history(title, fields)` |

There is no `apply()` where the params must name a target or the binding has no `default` selection. Every form sends `{prefix}limit=max` (`BindingSupport.sized`) unless the params set a limit or the form cannot take one. A call that sets something is written with parentheses (`limitMax()`), a reader without. `BindingStyleSpec` pins the tier line, the limit and the absence of default arguments.

**The rule for response types:** a response type never uses `Option` to mean "this prop was not requested". A module with selectable props takes a `Fields` selection: one `Fields` value per prop value, a `default`, rows read by field name, and a field that was not selected does not compile. Inside a selection a field is plain when the server always sends it for that prop, `Boolean` for a flag, and `Option` only when the server can omit it for a selected prop. Whether it can is decided by reading the module's PHP source in MediaWiki (a recording cannot show an omission), and the field's scaladoc gives the reason. An empty string or 0 that means "none" reads as `None` (`optionalId`, or a `computed` field).

- A `prop=` module: follow `Categories.scala` (a selection over array rows), `Links.scala` (fixed rows) or `Info.scala` (fields of the page object). The label is the response key; `optionalId` reads an id of 0 as none; `Gate.Always` marks fields sent by default, `Gate.anyOf` a field that several props bring. The prop parameter comes from the selection (`BindingSupport.propParameter`), `BindingSupport.propForm` refuses a caller's `{prefix}continue`, and a revision module with content sends `{prefix}slots=main` (`BindingSupport.mainSlot`). `decode` may require a key the server sends for every existing page; `decodeSlice` tolerates the absence of every key. Set `pageLimit` when the module caps the pages of one request, and `declinedContinuation` when its continuation depends on how many pages a request holds.
- A `list=` module: `ListModule.apply`, or `ListModule.generator` when `meta.generator` is true; with a selection `BindingSupport.selectedList` (`UserContribs.scala`), or `selectedGenerator` (`RecentChanges.scala`).
- A call: follow `SiteInfo.scala` for an `ApiCall`, `Compare.scala` for one of a selection, `Revisions.history` for a `PagedCall`.
- A model gets upickle readers when the response needs one, and a pure `toRecord` when other sources can produce it, with a `recordFields` selection when its fields are chosen per call.
- Fixtures go under `api/core/src/test/resources/{module}/`, the spec in the test package `modules` (see `CategoryMembersSpec`).
- The line in `BindingsOracleSpec` checks the parameters and enum values, generator forms included, against the snapshot.
- A typed write: follow `Edit.scala`. Build on `params.toRequest`, never with a `token` parameter of your own; `decode` checks `response.isDryRun` first; `mapError` maps the action's own codes to a sealed error under `ModuleError` through `BindingSupport.writeError`. Leave `badtoken`, assertion failures and the retryable codes (`maxlag`, `readonly`, `ratelimited`) to the session and the pipeline; only their exhausted retries (`RetriesExhausted`) may be mapped.

## Tests

- Fixtures are read with `Fixtures.load` or `TestFixtures.loadFixture`. A spec scripts the exact parameters of each request with `ScriptedBackend` (`Step.api` adds the fixed ones, `Step.exact` does not) on `TestWiki.config`, and ends with `assertExhausted()`. `VirtualTime` stands in for sleeps and the clock.
- `TestSession.loggedIn(steps*)` is a wiki that has logged in; `Step.user` and `Step.write` add what its requests carry. A spec that writes without a login sets `anonymousWrites = true`. The steps of an edit are in `EditTesting`.
- What must not compile is tested with `typeCheckErrors`.
- `IdKeyCheck` compares the kind of each id, namespace, title and user key, a selection's or a `DeclaredKey`'s, with `id-keys.tsv`. `DeclaredKeyUses` goes by the text of the binding and the model files: one that names a model with `keys` has `{Model}.keys`, one that names a key of `PageKeys` declares it. The scalafix rule `NoHandReadId` refuses the usual reads that neither sees. Review the rest: a computed field; an id read into a name, by a helper, a summoned reader or `transform(reader[…])`; a key of another binding (`Users.BlockIdKey`), or one that a helper's file or another object's method reads; the place a binding gives a model's keys, and a second place of the same model; a model that leaves out the keys of another in its file; a key placed by `.at` in a method; a wildcard import of `PageKeys`; and a declared key that nothing reads.
- A `DeclaredKey` that is absent or mistyped fails with a `query.KeyFailure`, which has the list, the module or the field, the key's path and the row, and the index of a row under a key (`parse: $['links'][1]: key title is absent in {…}`). `ListModule`, `Fields`, `FixedRows` and `BindingSupport.readAnswer` add the name, so a decoder adds none; one that uses none of them calls `KeyFailure.within`.
- `GeneratedSetBehaviours` checks a set's generated classes against its snapshot. A new write action needs its line in the set's `WriteActions`.
- `ContainerWiki` takes only a loopback endpoint and checks the site's name before the first login or write.
- The response oracle (`oracle/`, `Container`, run locally only) seeds a wiki, reads every typed read binding's module as an anonymous reader, a sysop and a suppressor, and compares the fields with what the server sent. An accepted difference is an entry of `OracleTable`, an expected refusal one of `OracleRefusals`, each with its reason; one that nothing uses fails. The modules of `RecordedModules` have no binding: their facts are recorded and not judged. The report is in `target/response-oracle/summary.md`. A container takes about 1,000 seedings, then `down` and `up`. [Its design](../../docs/superpowers/specs/2026-12-17-response-oracle-design.md).
- `PipelineTestingSpec` pins the gate that the concurrency tests rely on (`CountingLimiters`).
