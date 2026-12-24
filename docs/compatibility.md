# Compatibility

This page is the policy for the published artifacts: `mediawiki4s-model`, `-core`, `-testkit`, `-cats`, `-zio`, `-pekko`, `-ox`, `-ext-wikibase`, `-ext-wikimedia`, `-apidocs`, `-cli`, `-dumps`, `-dumps-categories`, `-pageviews`, `-tables`, `-tables-csv` and `-tables-json`. `sbt compatCheck` (CI's `compat` job) enforces the binary and TASTy part against the last release.

## Versions

Every artifact of a release has the same version, and a classpath holds them at one version. `private[mediawiki4s]` members are the interface between the artifacts and are not covered by anything below.

## Scheme

The versions follow `early-semver`. Before `1.0.0`, `0.y.z` to `0.y.(z+1)` is binary and TASTy compatible and `0.(y+1).0` may break. From `1.0.0`, only a new major version may break. Before 1.0, breaking changes are expected: a `0.(y+1).0` release makes them whenever they are needed.

## What "typed" promises

A generated `{Module}Params` method sends the wire name and the value form that the set's snapshot documents; it does not promise that the target wiki accepts them (`wiki.site.require` answers that).

A field that was not selected does not exist on the row (it does not compile). A field that is not `Option` is one the server always sends for the request the binding makes, decided from the module's PHP source; an `Option` field is `None` only when the server left the value out for a requested property. Unknown keys are ignored. A selected row has exactly the selected fields.

In a query (`wiki.query`), this is the promise for a found page's row, read from everything its batch brought: a field of the page that is plain (not a flag) there, such as `Info.default`'s `touched`, `lastrevid` and `length`, is one MediaWiki sends for every existing page on 1.35 and later. An answer that lacks it, or holds a value that does not read, on a found page fails the step with a `DecodeError`, never a made-up value; one such case is known: before 1.43 a wiki with a broken `$wgServer` writes `false` for `Info.url`'s addresses. The slice row, which `fragments` gives for every page and `pages` and `batches` give for a known page (missing here, known to the wiki), promises none of this: each of its fields is an `Option`, `None` when the answer did not carry it, and a field that is an `Option` already becomes `Option[Option[A]]`. A module whose data arrives whole, such as an array of rows, has the same row type in both.

## Ids

A page id is `id.PageId`, a revision id `id.RevisionId`, a user's id on one wiki `id.UserId`, a CentralAuth global account's id `id.GlobalUserId`, a log entry's id `id.LogId`, a recent change's `id.RecentChangeId`, a block's `id.BlockId`, an AbuseFilter log entry's `id.AbuseLogId`, an AbuseFilter filter's `id.AbuseFilterId` and a deleted file version's `id.FileArchiveId` (in `mediawiki4s-model`), each an opaque type over `Long`: it costs nothing at run time and is read and written as the number, the wiki's wire form, but a `Long` is not taken for it nor it for a `Long`, and one kind of id is not taken for the other. `PageId(101)` and `RevisionId(7001)` make one, `.value` gives the number back, a pattern matches it as `PageId(101L)`, and it prints as its number. Each compares with `==` only with an id of its own kind (a `CanEqual` given in its companion). A generated setter of an id takes the id (`EditParams().pageid(id)`, `.baserevid(rev)`, `QueryParams().pageids(PageId(101))`): the `integer` parameters `codegen/src/main/resources/id-params.tsv` names, and no `Long` overload stays. `RevisionDelete(params)` keeps the items' ids as `Long`, since its `type` decides what they are; `RevisionDelete.revisions` gives `RevisionId`s, `RevisionDelete.archived` the deleted revisions' timestamps and `RevisionDelete.logEntries` `LogId`s. `mediawiki4s-model` depends on no JSON library, so the ids' upickle codecs are `core`'s: a caller who reads or writes an id with upickle, or derives a reader of a case class that holds one, imports `ua.org.wikimedia.mediawiki4s.json.IdCodecs.given`. A log id is never 0 (`recentchanges`' log id of 0 reads `None`). A user id is never 0, which MediaWiki sends for no account: an anonymous session's `session.UserInfo.id` is `None`, and an unregistered contributor is `Contributor.Unregistered` or `Ip`, with no id (only `model.UserLookup.MissingId` carries back the id a caller asked for, whatever it was). A namespace is `title.Namespace`, an opaque type over `Int` with the core namespaces as constants (`Namespace.Main`, `Namespace.File`, …) and `Namespace(100)` for a wiki's own: read and written as the number, compared with `==` only with another namespace, never taken for an `Int` nor an `Int` for it (0 is the main namespace, so it has no `IdNumber`). A generated setter takes it too (`CategoryMembersParams().namespace(Namespace.File)`). A user is `user.UserName` (an account's name, an opaque type over `String` whose constructor reads `_` as a space) or a `user.UserTarget` (`Name`, `Temp`, `Ip`, `Interwiki`, `Range`, `Id`; `UserTarget.Actor` the four that act): an answer's user is an `Actor` (decided by the server's `anon` and `temp` flags where it sends them, by the user id or the name where it does not), an account's name a `UserName`, `session.UserInfo` has `user` in place of `name` and `anonymous`, and the conveniences keyed by a user take these types, with no `String` overload. A generated `user` setter takes the forms its parameter's `subtypes` name and no `String`: a bare `UserName` or `UserTarget.Name` where it takes a name, `UserTarget.Actor` where it takes all four actor forms, `UserName | UserTarget` where it takes all six (`BlockParams().user(UserTarget.Range("192.0.2.0/24"))`, `RevisionsParams().user(UserName("ExampleUser"))`). `title.UserName` moved to `user.UserName`.

## What the gates see

MiMa compares class files; TASTy-MiMa compares signatures as the compiler sees them. A named tuple erases to a tuple, so a renamed, added or retyped field of a selected row is invisible to MiMa: TASTy-MiMa reports it, and the compile-time tests fail first.

## What a snapshot refresh may change

In a compatible release a refresh may add a module, a parameter method, an enum case or a known case of an open enum; change scaladoc; or mark something deprecated.

These wait for a breaking version: a removed or renamed module, method or enum case; a setter whose argument type changed (a closed enum that became open included); a parameter that became required. Until then the refresh pull request stays open, and a parameter the snapshot lost stays reachable with `param(wireName, value)`.

The dump tables of `mediawiki4s-dumps` (`dumps.tables`) are generated from a snapshot too (`snapshots/tables/`). In a compatible release a refresh may add a table, a column or a case of a column's enumeration, and change scaladoc. A removed or renamed table, column or case waits for a breaking version, and so does a column whose type changed (one that became an `Option`, or no longer is one, included). A table that Wikimedia stops publishing keeps its object until then; its documentation names the run it was recorded from. A column the library does not know is read with `raw`.

## Not promised

- Source compatibility: a new enum case can make a `match` without a default non-exhaustive.
- A new field of a fixed row is a breaking change and is made only in a breaking version; a selection gains new fields without breaking a caller who did not select them.
- What a wiki answers.
- In `mediawiki4s-dumps-categories`, the layout of the file `CategoryGraph.save` writes: it may change in any release, and a file of another version loads as `None`, to be read from the run again.
- `codegen`, `apidocsGen`, `smoke`, `examples`, the bots under `bots/` and the layout of `snapshots/`.
- In `mediawiki4s-apidocs`: the layout of the docs resource (`docs.json`), the exact text a snippet is written in (a snippet, with `Snippet.Prelude` and the imports its header names, compiles against the generated classes of the same version and builds the same request, with these exceptions: by default (`SnippetOptions.Default`, or any options with `redactSecrets`) the value of a secret or sensitive parameter, one `ApiRequest.isSecret` names or the docs mark `sensitive`, is written as `"<redacted>"`, so the snippet no longer sends it; the request's file parts are left out; a name given more than once keeps its last value; and an action the docs do not know is written as a plain `ApiRequest`, without `toRequest`'s post, write and token type. Its layout and comments may change), the text of the help (it follows the wiki's messages and changes with a snapshot refresh) and the order of the findings.
- In `mediawiki4s-apidocs`, the typed form (`SnippetOptions.typed`, which `mwx --print-code` writes): the promise above is about the raw form. A snippet written as a call of the bindings (`Snippet.typed`) needs a `wiki: Wiki[Identity]` in scope and the bindings its header names, and the request it sends is not the request it was written from: the session's `token` and the library's own parameters (`format`, `formatversion`, `errorformat`, `assert`, `assertuser`, `maxlag`, `continue`) are left out; the binding sends what it adds by itself though the request lacks it (such as `{prefix}limit=max`, its default selection's prop, `{prefix}slots=main` with content, `SiteInfo()`'s `siprop`); and the prop values may go in another order. Which requests have a typed form may change in any release, and `Snippet.NotTyped`, the reasons a request has none, may gain cases, so a `match` on it needs a default case.

## The command-line layer and `mwx`

`mediawiki4s-cli` is published and its Scala API is the package `cli` (`Terminal`, `Masking`, `Span`, `CtrlC`, `StopSignal`, `ExitStatus`, `HelpLayout`, `Suggest`, `Completion`, `Shell`, `UsageError`), under the binary rule above. The package `cli.mwx` is the tool itself, and only two of its definitions are public: `Main` (the main class `cs launch` starts) and `Mwx.run`, which runs a command line on a backend and gives its lines and its `ExitStatus`; their signatures are under the binary rule. Everything else in `cli.mwx` (`Run`, `CommandLine`, `Options`, `Facts`, `Io`, …) is `private[mediawiki4s]`, the program's implementation, which neither gate checks (see "Versions"). The `mwx` command line (its options, words, output formats, exit statuses and the text of its messages, help and resume tokens) is not promised before 1.0 and may change in any release, whether it is started by `Main` or by `Mwx.run`; the same holds for the completion stubs it writes.

## MediaWiki versions

`core` supports MediaWiki 1.35 and later and is built against 1.47: its generated classes, closed enumerations and required parameters are those of stock 1.47.1 (`snapshots/core/`), and a wiki of another version may lack some of them. 1.47 is a long-term-support release of 30 November 2026, supported until November 2029; 1.43, the legacy long-term-support release, is supported until December 2027 (<https://www.mediawiki.org/wiki/Version_lifecycle>). `wiki.site.require` answers only whether a wiki has a module, not whether it takes a parameter or a value: one it lacks comes back as the wiki's warning or refusal.

The range rests on the version scan of 18 December 2026 against 1.47, which `scripts/version-scan.sh all` reproduces (its output is not kept in the repository). It ran the latest release of each minor version from 1.27 to 1.47 (1.35.13, 1.39.17, 1.43.13, 1.46.5, 1.47.1, …) and 1.48.0-alpha. It rates 1.47 and 1.48 as unchanged, and each version from 1.35 to 1.46 as a change of requests only, from the parameters, the prop value and the bounds below; none of them breaks the pipeline or the session.

- On every minor version from 1.35 to 1.48, the wiki answers each typed read binding's requests as 1.47 does (accepted, or refused for the same reason, code for code), but for the prop value `tempexpired` and the `iiurlwidth` bounds below. On 1.35, 1.39, 1.43, 1.47 and 1.48 the response oracle also read every read binding's fields from what the server sent, with no seeding gap: every read binding but `users`, `allusers`, `imageinfo` and `logevents` works there as it is, and those four differ only as this list says.
- Some optional parameters of the typed writes are newer than 1.35 (`move`, `protect`, `purge` and `revisiondelete` lack none on 1.35):

  | Write | Parameters | First minor version that has them |
  |---|---|---|
  | `delete` | `deletetalk` | 1.38 |
  | `undelete` | `undeletetalk` | 1.39 |
  | `edit` | `returnto`, `returntoquery`, `returntoanchor` | 1.41 |
  | `block` | `id`, `newblock` | 1.44 |
  | `block` | `actionrestrictions` | 1.45 |
  | `block` | `createpagenamespacerestrictions` | 1.47 |
  | `upload` | `autotext`, `license` | 1.47 |

  An older wiki ignores one a caller sets, with a warning (`WikiConfig.onWarning`), and the write succeeds without its effect: a `delete` with `deletetalk` on 1.37 deletes the page and keeps its talk page. The scan sends no write, so these come from the versions' parameter lists. Some values are newer too: `block`'s `pagerestrictions` takes any string on 1.35 and 1.36 and a title from 1.37; up to 1.44, `edit`'s `contentmodel` and `contentformat` lack `vue` (and on 1.35 `unknown` and some formats), and `purge`'s `generator` lacks `trackingcategories`.
- The prop value `tempexpired` of `users` and `allusers` is new in 1.46: 1.35 to 1.45 answer a request that selects `Users.tempexpired` or `AllUsers.tempexpired` with an `unrecognizedvalues` warning (`WikiConfig.onWarning`), and the field reads `None`.
- Fields whose keys an older version never sends, so they always read none there (the scan rates them "read but never sent" on 1.35, 1.39 and 1.43, which is expected):

  | Field | Reads none before | As |
  |---|---|---|
  | `UserBlock.autoblocking` | 1.46 | `None` |
  | `Users.tempexpired` (and `AllUsers.tempexpired`) | 1.46 | `None` |
  | `UserBlock.hidden` | 1.47 | `false`, for a hidden block too: a reader with `hideuser` sees hidden blocks on every version, and a reader without it only on 1.46 |
  | `ImageInfo.thumb`'s `thumbattribs` | 1.47 | `None` |

  The `tempexpired` boundary is the scan's (the request layer: the prop value is unknown up to 1.45). The other three boundaries are from MediaWiki's PHP source (`ApiBlockInfoHelper` and `ApiQueryImageInfo`, REL1_46 and REL1_47; for `hidden`, `ApiQueryBlockInfoTrait`, `HideUserUtils` and `DatabaseBlockStore` of REL1_35 to REL1_47: up to 1.45 every hidden block hides the name and such an account is left out for a reader without `hideuser`, 1.46 adds a hidden block whose name stays shown and lists it to every reader, and 1.47 lists it only to a reader with `hideuser`); the scan saw those keys not sent on 1.35, 1.39 and 1.43 and sent on 1.47.
- A restriction the bindings do not check: from 1.45 `imageinfo`'s `iiurlwidth` has a minimum of -1 and a maximum of 2560 (and `iiurlheight` a minimum of -1); 1.35 to 1.44 have no bounds. `ImageInfo` refuses a width below 1 and sends any other unchanged, so one over 2560 is out of range from 1.45 (the scan sent 120 and did not measure the answer to a larger width).
- Differences the bindings absorb: `imageinfo` sends an empty `extmetadata` as `[]` in some rows on 1.35 (read as an empty map); `logevents` never sends `revid` on 1.35 and 1.39 (the field is an `Option`). The JSON fields `LogEvents.details` and `RecentChanges.loginfo` hold what each version writes: 1.35 to 1.43 lack a block's `blockId` and `duration-l10n`, and a protection's entry has `details`, `description` and `cascade` on 1.35 and 1.39 in `logevents` (on 1.35 in `recentchanges`). 1.47 and 1.48 send keys that no field reads (the raw tier has them), which are ignored; of these, 1.48's only new ones are `paraminfo`'s `allowId` and `info`'s `watchlistlabels`, while the keys newer than 1.43 under the props the bindings select (`blockautoblocking` and `tempexpired` of 1.46, `blockhidden` and `thumbattribs` of 1.47) are read as the fields above. 1.48 also adds `block`'s optional `deferred`, the log type `deferredblock`, the `suppress` actions `materialize` and `unblock` and the right `deferredblock`, which the generated classes, of 1.47, lack.
- Below 1.35 the bindings break: `compare` has no `prop=timestamp` (1.30 to 1.34; no `prop` at all before 1.30), and `alldeletedrevisions` is refused on 1.27 to 1.33 (`permissiondenied`, `adrpermissiondenied` on 1.27 and 1.28), where 1.47 answers it; before 1.32 there are no `rvslots`, `arvslots` and `adrslots`, so revisions' content is not read; 1.27 and 1.28 have no `errorformat`, so their warnings come in an older form the pipeline does not read, and 1.27 has no `assertuser`, which the pipeline and the session send with every request. The scan rates a request change (R) for 9 to 13 typed bindings on each of 1.29 to 1.34, and 1.27 and 1.28 accept none of the scan's 636 requests (each is warned or refused).
- W3Techs (<https://w3techs.com/technologies/details/cm-mediawiki/1>) counted at least 76.5% of MediaWiki sites on 1.35 or later on 18 December 2026. It is a lower bound: W3Techs' per-site versions lag the sites' upgrades, and wikis upgrade but do not go back. `docs/version-scan/census.md` has the sources.

## Platforms

Built with the Scala version of `build.sbt`; a consumer needs that minor or a newer one. Java 21 or later. No Scala.js, no Scala Native. MediaWiki 1.35 or later for `core` ("MediaWiki versions" above). The packs' snapshots are of MediaWiki 1.48.0-wmf.8 (2026-12-13); whether a wiki of another version has a module is `wiki.site.require`'s answer.
