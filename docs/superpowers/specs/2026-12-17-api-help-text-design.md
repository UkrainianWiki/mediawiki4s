# API help text: recorded descriptions and their uses (design, 17 December 2026)

**Status:** design, approved; plan: [2026-12-17-api-help-text.md](../plans/2026-12-17-api-help-text.md). It precedes the command-line front end of the architecture
design's "Later modules" ([architecture design](2026-11-30-api-client-architecture-design.md)) and
gives it, and a later user interface, the text they need. The CLI itself is a separate project.

## Intent

`paraminfo` can describe every module, parameter and enumeration value in words, and give the
module's own examples. The snapshots record none of it (the crawler asks with `helpformat=none`),
so the generated classes say only `` `cmtitle`: string ``, and a command line built on the registry
would have help of the same kind. Recording the help once and carrying it through the generator
serves five uses:

| Use | What it gets |
|---|---|
| Scaladoc of the generated classes | The description on each class, setter and enumeration case, in the sources and the javadoc jar; nothing more at run time |
| MediaWiki's examples | Each module's examples as code, and a test that every example can be written with the typed setters |
| Printed code (`--print-code` later) | A request rendered as Scala over the generated classes, each setter commented with its description |
| Help for a CLI or a UI | One runtime artifact with the text, read lazily, kept out of `core` |
| Error reports | A front end explains an `ApiError` by checking the request against the recorded parameters and showing their descriptions and allowed values; `core`'s errors stay data |

## Goals

- Record, per set (`core`, `wikibase`, `wikimedia`), each module's description, help URLs and
  examples, each parameter's description and notes (`info`), and each enumeration value's own
  description where the module has one, in English.
- Keep the message keys beside the text, so another language can be added later without a new
  recording format.
- Scaladoc from the recorded text in every generated class, setter and enumeration case.
- A published artifact `mediawiki4s-apidocs` (depends on `core` only) with: the recorded text of the
  three sets as a resource; the code names of the generated classes; a snippet emitter (a request
  as Scala code); MediaWiki's examples as data and as code; and an explainer of request errors.
- A test that each of MediaWiki's examples, rendered by the emitter, compiles and gives back
  exactly the example's parameters.

## Non-goals

- The CLI (`--help`, `--print-code`, `mwx examples`, error display): a later project wires these
  to the artifact's functions.
- Other languages than English (the keys make it possible later; nothing renders them now).
- Changing `core`'s errors, `ParamMeta` or `ModuleMeta`: `core` users carry no help text.
- Typed bindings for more modules.

## Anti-goals

- Help text in `core`'s class files or its jar.
- A second converter or renderer of the same wikitext (one in the generator, see below).
- Parsing the text of a server's error message to find the parameter it names.
- A name that people define on a wiki, or a person's name, in a recorded file (the set's
  `enumsAsString` rule extends to help).
- A snapshot file edited by hand.

## Constraints (from the repository)

- The generated-code rule: a change of the generator's inputs and the regenerated files is one
  pull request; the hand-written code that uses them is the next one.
- `codegen` depends on no project of the build.
- The Wikimedia sets are recorded by hand on the owner's request, one wiki at a time, 60 s apart,
  never by a workflow, with the project page as the crawl's contact (`codegen.Main.ProjectAgent`);
  `core` is recorded from the container, anonymously.
- `CrawlLimits` bound every crawl; the help passes count against them.
- Regeneration runs on Temurin 21; CI's `generated` job refuses any difference.
- Compatibility: before 1.0, `0.(y+1).0` may break. This project adds to
  [docs/compatibility.md](../../compatibility.md) a plain statement that breaking changes before
  1.0 are expected and made when needed, and lists the new artifact. The resource's layout and the
  emitter's exact output are not promised.

## Licence

The recorded text is MediaWiki's and its extensions' message text (`i18n/api/en.json` and the
extensions' equivalents), almost all GPL-2.0-or-later. The owner decided to relicense the project
under the GPL, as the jury tool wlxjury is, so the text may go into the scaladoc of `core` and the
packs and into the resource of `mediawiki4s-apidocs`.

- **GPL-3.0-or-later** for every artifact and the repository. *(My call: the dependencies sttp,
  ox, pekko, zio and decline are Apache-2.0, which is compatible with GPL-3.0 and not with
  GPL-2.0-only; MediaWiki's GPL-2.0-or-later text may be used under 3.0.)* No version has been
  released, so no published artifact carries the old licence.
- The relicensing is the first pull request of this project, before any recorded text lands:
  `LICENSE`, `licenses` in `build.sbt`, and every document that names Apache-2.0 (README,
  CLAUDE.md, `docs/releasing.md`, `docs/mediawiki-client-code-entry.md`). Plans and research notes
  are records and stay as written.
- Each module's `licensetag` and `licenselink` (which `paraminfo` reports and the snapshot drops
  today) are recorded in its help file, and the resource of `mediawiki4s-apidocs` carries them, so
  the text of each module is attributed to its source. A module whose licence is not compatible
  with GPL-3.0 gets no recorded text (the recording reports it), only its help URL.
- What it means for users: a program that includes the library and is distributed must be under a
  GPL-compatible licence; a bot or service that is run, not distributed, is not affected. The
  "Other languages" route of the architecture design (a Java facade, a sidecar) inherits the same
  licence.

## Approaches considered

1. **Help in `ParamMeta` and `ModuleMeta`** (generated into `core`). Every user of `core` carries
   the text; error explanations could live in `core`. Rejected: cost for every user, and the owner
   chose a separate module.
2. **Help fetched from the live wiki at run time** (`paraminfo` with `helpformat=wikitext`).
   No recording, any language, but no scaladoc, no offline help, no example tests, and a request
   per `--help`. Kept only as a later option of the CLI (`--live`).
3. **Recorded beside the snapshots, rendered by the generator into scaladoc and into a resource of
   a separate artifact** (chosen by the owner). Costs a recording change and a new artifact; serves
   all five uses from one source.

## Design

### Recording

- **Modules and help are always recorded together** (owner's decision), in one run of
  `snapshotParamInfo`, so a set's module files and help files share one date and one MediaWiki
  version and never drift apart. There is no help-only mode. The module pass keeps
  `helpformat=none`, so the module files keep their format; whatever changed on the wiki since the
  last recording comes in with the help, as an ordinary refresh (nothing has been released, so it
  breaks no promise). `Snapshot.read` fails when a help file and its module file disagree (a help
  file without a module file, or a parameter or value the module file lacks).
- The crawler's help passes go over the same module list in the same run and write
  `snapshots/{set}/help/{path}.json`, one file per module file, with: the module's `description`,
  `helpurls` and `examples` (`query`, `description`), and per parameter its `description`, its
  `info` items and, per enumeration value, the value's own description. Every text is English
  (`uselang=en`) and keeps the message keys and parameters it came from.
- **First task, a spike:** record three modules of the container (`query+categorymembers`,
  `query+revisions`, `edit`) with `helpformat=raw` and with `helpformat=wikitext` and decide how
  the text of each value is paired with its value. What the code says (REL1_43
  `ApiParamInfo::formatHelpMessages`): `raw` gives a list of `{key, params}` per text, with
  `forvalue` on a value's message; `wikitext` gives the texts joined into one string, a value's
  text rendered by `ApiHelpParamValueMessage`. Candidate methods: two passes paired by position,
  or the `raw` pass alone with the text of each key fetched through `meta=allmessages`. The method
  that pairs every value of the three modules without guessing wins; the spike's finding goes into
  the plan before the recording task.
- The help files follow the snapshot rules: `Snapshot.read` fails when a help file has no module
  file or names a parameter or value the module file lacks; the manifest lists help files as it
  lists modules; a parameter of the set's `enumsAsString` has no per-value text recorded.
- Privacy, done mechanically at recording, never by hand-editing a file *(my call)*:
  - An example is dropped when it gives a parameter of type `user` (in the module file) a value
    outside a fixed list of placeholder accounts kept in the crawler (`Example`, `ExampleUser`,
    `Alice`, `Bob`, `FooBot`, `WikiSysop`, and documentation IP addresses); the manifest lists the
    dropped examples. Article titles and item ids (`Albert Einstein`, `Q42`) are not account data
    and stay.
  - `set.json` may list further examples to drop (`excludedExamples`, module path and index) for a
    case the rule does not catch.
  - The descriptions themselves, including a wiki's local override of an `Apihelp-*` message,
    pass the private-strings check and the review of the recording's pull request, as snapshots
    are read for names today.
- The golden sample set (`codegen/src/test/resources/golden/snapshots/sample`) gets help files
  covering each form: a module and parameter description, `info`, per-value text, an example, a
  link to another module, a list.

### Text model

- One converter in `codegen` (`HelpText`) reads a recorded wikitext string into a small inline
  model: plain text, code (`<var>`, `<kbd>`, `<code>`, `<samp>`), a link to a module
  (`Special:ApiHelp/{path}`), an external or wiki link with its label, emphasis, and list items.
  Markup it does not know is dropped and its text kept; HTML entities are decoded.
- The generator renders the model to scaladoc (a module link becomes a link to its generated class
  when the set has it; `*/`, `@` and `$` escaped) and writes the same model, as JSON, into the
  artifact's resource. The runtime renders the model to plain terminal text and to Markdown; it
  never sees wikitext.

### Generated scaladoc

- Class: the module's description, then the existing line (`Parameters of ...`), then its help
  URLs and its examples as query strings.
- Setter: the parameter's description first, then the existing type line; `info` notes after.
- Enumeration case: the value's description where recorded.
- `compatibility.md` already counts a scaladoc change as compatible.

### The artifact `mediawiki4s-apidocs`

Package `ua.org.wikimedia.mediawiki4s.apidocs`, an sbt project `apidocs`, published, depending on
`core` only (it needs no pack: the resource names their modules).

- **Resource:** one generated JSON file per set,
  `apidocs/src/main/resources/ua/org/wikimedia/mediawiki4s/apidocs/{set}/docs.json`, written by
  `sbt generateModules` into the directory a new `docsOutput` key of `set.json` names, read
  lazily on first use per set. It holds per module: the text model of each description, the
  licence, the help URLs, the examples (an example without a text has a `null` description),
  whether the module takes dynamic parameters, and the code names: the class name and package,
  each parameter's setter name (for a required argument, its argument name of `apply`) and form
  (single, variadic, flag, limit with `limitMax()`, `{name}All()`, templated with its variables),
  and each enumeration value's case name and whether the enumeration is open. The names are
  written bare: a consumer that writes code puts a Scala hard keyword in backticks. Per parameter
  it also holds its facts: its kind (the type name; a text-like type keeps its own name and a type
  the generator does not know is written as it is, which a consumer reads as unknown), its role,
  its limits and ranges, `maxBytes` and `maxChars`, whether it selects submodules and the prefix
  their parameters take, its notes (`info`) as named entries, and an enumeration's internal
  values (never cases). A value of an open enumeration that the class leaves out of its cases has
  no entry.
- **Docs lookup:** a module, a parameter or a value of any recorded set by path and wire name.
- **Snippet emitter:** a request's parameters (an `ApiRequest`, or a path with wire parameters)
  rendered as Scala over the generated classes: the action's class with its setters, and for a
  request with submodules (`query` with `list`, `prop`, `meta` or `generator`, its `g`-prefixed
  parameters included) each submodule's class, combined with the API that exists today
  (`ApiRequest(action, (… .toParams ++ … .toParams)*)`); a value outside a closed enumeration, an
  unknown parameter or a dynamic one falls back to `param(wireName, value)`; optionally each setter
  with its description as a comment. No change to `core`. *(My call: a combining helper in `core`
  would make snippets shorter; it is left to a later pull request if the CLI wants it.)*
- **Examples:** each module's MediaWiki examples (query, description, text model) as data, and
  through the emitter as code.
- **Explainer:** given an `ApiError` and the request that failed, the request is checked against
  the recorded parameters for an unknown parameter name, a value outside a closed enumeration, a
  required parameter missing, or more values than the limit (the resource carries each parameter's
  limits and ranges, so the caller passes no `ModuleSet`), and each
  finding comes back with the parameter's description and allowed values. It applies to the error
  codes of parameter validation (`badvalue`, `missingparam`, `paramempty`, `unknown_*` and the
  others the plan lists from MediaWiki's `ParamValidator`), never reads the error's text, and
  returns nothing for other errors. The same check can run before a request is sent.

### Examples as a test

- After the generator, `sbt generateModules` runs the emitter over every recorded example and
  writes the snippets into the artifact's test sources (one generated file per set), so they compile
  with the tests; a spec runs each and compares its parameters with the example's query, exactly.
  `codegen` stays independent: the step is the `run` of a small unpublished project beside the
  artifact (`apidocsGen`), added to the alias, so stale snippets never stop it from compiling. An
  example that cannot be written with the typed setters fails the test unless it is listed, with
  its reason, in a hand-kept table of the spec (as `WriteActions` is for writes).
- CI's `generated` job covers the snippet files as it covers the generated classes.

### Pull requests

0. The relicensing to GPL-3.0-or-later (see "Licence"); nothing else.
1. The spike's result in the plan (no pull request of its own).
2. Generator inputs and regenerated files: the crawler's help passes, `Snapshot` read and write of
   help files, `HelpText`, the scaladoc and the resource output, the golden sample, the `core`
   recording and its regenerated classes and resource, the new project with its resource only,
   `set.json` keys.
3. The Wikimedia recordings (owner, by hand: modules and help together) with their regenerated
   files and the sets' `WriteActions`, in the same pull request as 2 or the next, as the owner's
   schedule allows. Should the refreshed modules break a hand-written binding, its fix follows in a
   pull request of its own, as the generated-code rule requires.
4. The hand-written artifact code: lookup, emitter, examples, explainer, the snippet step and its
   generated test sources, specs; `compatCheck` and the published-artifact lists
   (`docs/compatibility.md`, README, CLAUDE.md, `docs/releasing.md`), the pre-1.0 statement.

## Left to the builder

The names of the classes and methods of the artifact (other than its package and artifact name),
the JSON layout of the help files and the resource, the inline model's exact cases, how the
scaladoc is wrapped, the snippet's formatting, how the lazy reading is cached, and the test names.
