# Tagged sums

Date: 2026-12-31. Status: written, awaiting the owner's approval. This is the fifth and last step of
the opaque-types order the owner set in the opaque-ids design (`2026-12-22-opaque-ids-design.md`,
"Continuation: names, titles and sums"). That design already decided the shape of a sum and named
the first cases. This design adds what the owner decided on 2026-12-31: the sums go in the generator
too, the single setters of a group are removed, and pull requests 2 and 3 are under the
generated-code exception.

## Intent

Some values of a request cannot be typed one parameter at a time, because their kind depends on
another parameter:

- **One parameter, several kinds.** `rvdiffto` takes a revision id or `prev`, `next` or `cur`.
- **Parameters that exclude each other.** `edit` takes `title` or `pageid`, never both. `compare`'s
  `from` side is a title, a page id or a revision.
- **Parameters that only mean something together.** `revisiondelete`'s `ids` are revisions, deleted
  revisions, file versions or log entries, depending on `type`.

Today every generated setter sends exactly one wire parameter. A caller can therefore set both
`title` and `pageid` on an edit, set two sides of a comparison, or pass log ids as revisions. The
wiki refuses the first two with `invalidparammix`. The third may delete the wrong thing.

This step gives each such group one generated setter that takes a tagged sum and sends exactly the
parameters of the case it is given. A wrong combination then does not compile. Answers whose shape
depends on a kind get the same treatment, so a recent change reads as an edit, a creation or a log
entry with the ids each one has. The later steps of the roadmap build on these types: the link
graph in `apidocs`, chaining in `mwx` and the pipeline API.

## Decided by the owner

From the opaque-ids design (2026-12-24):

- **Sums are tagged, never unions of opaque types.** An opaque type is its representation at run
  time, so `PageId | RevisionId` cannot be matched. A value whose kind depends on something else is
  an enum whose case names the kind. A setter takes a union of exactly the cases its parameter
  allows; case classes are distinct at run time. The precedent is the generated `user` setters,
  which take `UserName | UserTarget.Name | UserTarget.Ip | …`, each from the `subtypes` recorded for
  the parameter.
- **The first cases:**
  - `revisiondelete`'s `type` with `ids`;
  - a recent change by its `type`;
  - `diffto`, a revision id or `prev`, `next`, `cur`;
  - `compare`'s exclusive sides (`torev` or `torelative`, and the same for `from`).
- **As strict as ids:** there is no `String` or `Long` overload.

Added on 2026-12-31:

- **In the generator too (option B).** A hand-kept table tells the generator which parameters form
  a group. One generated setter takes the group's sum and sends the right wire parameters. This also
  types the raw tier, and it covers every module with exclusive parameters, not only the four
  cases. The other option was to type the sums only in the hand-written bindings and keep one
  generated setter per wire parameter. It was not chosen, because it would leave about 30 groups in
  the raw tier open to misuse.
- **The single setters of a group are removed.** `EditParams.title` and `.pageid`,
  `CompareParams.fromrev`, `.fromid` and `.fromtitle`, and the separate `type` and `ids` arguments
  of `RevisionDeleteParams` go. Only the sum setter remains. Keeping both was the other option; it
  was not chosen because it keeps the misuse possible. There is no release yet, so only the
  repository's own call sites change. A caller that wants an unusual combination still has the raw
  `.param(…)`.
- **Pull requests 2 and 3 are under the generated-code exception** (see "Pull requests").

## What the sources say (MediaWiki 1.47.1, read 2026-12-31)

`paraminfo` carries nothing about exclusivity: a parameter has only its `index`, `name`, `type`,
`required`, `multi`, `default`, limits and `deprecated`. The help text says "Cannot be used together
with" for 35 parameters in 17 modules. The authority is the PHP, which checks the groups when the
request runs, through four helpers of `ApiBase`:

| Helper | Meaning | Sum |
|---|---|---|
| `requireOnlyOneParameter` | exactly one of them | a required sum: an `apply` argument |
| `requireMaxOneParameter` | at most one | an optional sum: a setter |
| `requireNoConflictingParameters` (since 1.44) | a trigger excludes others | folded into the sum it constrains |
| `requireAtLeastOneParameter` | one or more | no sum (several may be sent): a finding of `Explain` |

The checks in `includes/Api` of 1.47.1 are listed below. `getTitleOrPageId` and
`getTitleFromTitleOrPageId` call `requireOnlyOneParameter(title, pageid)` for the modules that use
them.

- **Exactly one.**
  - `title` or `pageid`: `edit`, `delete`, `protect`, `rollback`, `changecontentmodel`,
    `setpagelanguage`, `stashedit`.
  - `{prefix}title` or `{prefix}pageid`: `query+backlinks`, `query+embeddedin`,
    `query+imageusage` (through `ApiQueryBacklinks`), `query+categorymembers`.
  - `from` or `fromid`: `move` and `mergehistory`. `to` or `toid`: `mergehistory`.
  - `block` and `unblock`: `id`, `user` or `userid`.
  - `query+usercontribs`: `user`, `userids`, `userprefix` or `iprange`.
  - `patrol`: `rcid` or `revid`.
  - `userrights`: `user` or `userid`.
  - `stashedit`: `stashedtexthash` or `text`.
  - `upload`: `filekey`, `file` or `url`, unless `chunk` is set.
- **At most one.**
  - `block`: `newblock` or `reblock`, and neither together with `id` (`requireNoConflictingParameters`).
  - `parse`: one of `page`, `pageid` and `oldid`, and none of them together with `text`, `title` or
    `revid`.
  - `import`: `namespace` or `rootpage`.
  - `query+blocks`: `users` or `ip`.
  - `query+users`: `userids` or `users`.
  - `user` or `excludeuser`: `query+allrevisions`, `query+deletedrevisions`,
    `query+recentchanges`, `query+revisions`, `query+watchlist`.
  - `query+revisions`: `startid` or `start`, and `endid` or `end`.
  - `query+recentchanges`: `title` or `namespace`.
  - `query+logevents`: `title`, `prefix` or `namespace`.
  - `query+allusers`: `group` or `excludegroup`.
  - `query+contributors`: `group`, `excludegroup`, `rights` or `excluderights`.
  - `setnotificationtimestamp`: `timestamp`, `torevid` or `newerthanrevid`.
  - `query+random`: `filterredir` or `redirect`.
  - `query+langlinks` and `query+iwlinks`: `url` or `prop`.
  - `expandtemplates`: `prop` or `generatexml`.
  - `clientlogin`: `reauthenticate` or `continue`.
  - `compare`: `{side}text` or `{side}slots`, and `{side}section` or `{side}slots`.
- **At least one.**
  - `compare`: `fromtitle`, `fromid`, `fromrev`, `fromtext` or `fromslots`, and the same for `to`
    with `torelative`.
  - `edit`: `text`, `appendtext`, `prependtext` or `undo`.
  - `tag`: `revid`, `rcid` or `logid`.
  - `clientlogin`, `linkaccount`, `createaccount`: `continue` or `returnurl`.
  - `query+stashimageinfo`: `filekey` or `sessionkey`.

The help names three pairs that the PHP checks in other ways: `query+allimages`' `user` with
`filterbots`, `query+alldeletedrevisions`' `user` with `from`, `to`, `prefix` and `excludeuser`, and
the `unique` of `allfileusages`, `alllinks`, `alltransclusions` and `allredirects` with some `prop`
values. The builder reads where each is checked.

`compare` does not check exclusivity among `title`, `id` and `rev`: `ApiComparePages` takes the
first that is set. The sum still sends one of them, because a request with two is a mistake whose
result depends on the server's order.

## The design

### The table: `sum-params.tsv`

There is a new hand-kept file in `codegen/src/main/resources/`, sorted, its fields in its head like
the others. It has three kinds of line:

- **A group line:** the module path, the group's setter name, the check and the sum's type. The
  check is the PHP helper's: `only` (`requireOnlyOneParameter`: required, an `apply` argument),
  `max` (`requireMaxOneParameter`: optional, a setter) or `conflict`
  (`requireNoConflictingParameters`, since 1.44: optional, a setter). The type is either a shared
  sum (below) or `own`, a sum generated into the module's companion.
- **A case line:** the module path, the group's setter name, the case's name, and what the case
  sends. That is a list of members, each one of these:
  - a wire parameter whose value becomes a field of the case (`ids`, or `target?` for an optional
    field);
  - a wire parameter with a fixed value (`type=revision`, `reblock`, `rvdiffto=prev`);
  - a shared sum over wire parameters of its own (`parse`'s `Page(PageRef)` over `page` and
    `pageid`, below).
- **A `least` line:** the module path and the parameters of which at least one must be sent. It has
  no setter and no sum; `Explain` alone reads it, through `docs.json`.

A field's type comes from the member parameter by the rules that type its setter today:
`id-params.tsv`, `title-params.tsv`, `subtypes`, enums, namespaces and instants. The exception is a
member recorded as a plain `string` whose kind depends on the case. `revisiondelete`'s `ids` holds
revision ids, timestamps, file archive ids or log ids, and `rvdiffto` a revision id or a word. For
such a member the case line names the kind beside the member (`ids:RevisionId`,
`ids:Instant/yyyyMMddHHmmss`, `rvdiffto:RevisionId`). The encoding is named when it is not the
kind's usual wire form: a deleted revision is named by its whole second, and an instant with a
fraction of a second is refused inside `F`, as `RevisionDelete.archived` does today. Only a
`string` member may carry a kind, and such a member may not also have a line in `id-params.tsv` or
`title-params.tsv`.

Generation stops with a `GenerationError` in these cases:

- a line names an unknown parameter;
- a parameter is in two groups;
- a member that is not a plain `string` carries a kind, or a member with a kind also has a line in
  `id-params.tsv` or `title-params.tsv`;
- a shared sum's cases do not fit its members' types;
- two setters clash (`Renderer.checkClassNames`).

A completeness test, `SumParamsSpec`, sits beside `NameFilesSpec`. It fails when a parameter whose
recorded help says "Cannot be used together with" is in no group and not in a `SumLeftOut` list with
a reason. It also fails when a table line matches nothing. The PHP checks are not recorded, so the
test cannot see them. The table's head therefore names the MediaWiki version its groups were read
from, and `codegen/CONTRIBUTING.md`'s steps for a new MediaWiki gain one: read the four helpers'
calls again.

### Shared sums and module sums

A shape used by several modules is one hand-written type, so that one value passes to all of them.
That matters for chaining and the pipeline API.

- **`title.PageRef` in `model`:** a page by title or by id, used by 11 modules and by `parse`'s
  `page` and `pageid`. `Title` keeps the title form type class. A `categorymembers` group therefore
  still takes a `CategoryName` and sends `Category:…`, as its setter does today. One possible shape,
  for the builder to settle:

  ```scala
  enum PageRef:
    case Title[A](value: A)  // sent through the parameter's PageForm, FileForm or CategoryForm
    case Id(id: PageId)

  EditParams(PageRef.Title(PageTitle("Example")))                              // title=Example
  CategoryMembersParams(PageRef.Title(CategoryName("Example files")))  // cmtitle=Category:Example files
  DeleteParams(PageRef.Id(PageId(7)))                                         // pageid=7
  ```

- **In core:**
  - `DiffTo` (`Revision(id)`, `Prev`, `Next`, `Cur`), for the four deprecated `diffto` parameters;
  - `Compare.Side` (`Title`, `Id`, `Rev`; `Relative(prev | next | cur)` for the `to` side only:
    `from` takes the union without it);
  - `UserFilter` (`Only(user)` or `Except(user)`), for the five `user` or `excludeuser` pairs.
- **Module sums (`own`)** are generated into the module's companion from the case lines, for
  example:
  - `RevisionDeleteParams.Items`: `Revisions(ids, target?)`, `Archived(target, at)`,
    `OldFiles(target, at)`, `FileArchive(ids)`, `Logging(ids)`;
  - `BlockParams.Target`: `Change(BlockId)` (`id`), `User(user)`, `Reblock(user)` (`user` with
    `reblock`), `Another(user)` (`user` with `newblock`);
  - `UserContribsParams.By`: `Users(names)`, `Ids(userIds)`, `Prefix(text)`, `Range(cidr)`;
  - `ParseParams.Source`: `Page(PageRef)` (`page` or `pageid`), `Revision(oldid)` and
    `Text(text, title?, revid?)`. A case that holds a shared sum is how `parse`'s three ways stay
    exclusive, although `PageRef` has no `oldid`.

  The codegen knows each shared sum's cases and their field kinds, as it knows `UserTarget`'s today
  (`ScalaParam.userUnion`). It does not depend on `model`.

### What a group setter does

- **The setter sends its case and nothing else.** It first removes every member of its group, then
  sets the case's members. A second call therefore replaces the first.
- **An `only` group is an `apply` argument**, in the position of its first member, as the required
  `type` and `ids` are today. `EditParams()` with no argument no longer exists: an edit names its
  page. A `max` or `conflict` group is a setter.
- **Deprecated members.** A group of deprecated parameters (`diffto`) is a deprecated setter. A
  deprecated member that a newer form replaces gets no case and stays reachable through `.param`,
  with its reason in the table. Examples are `block`'s `userid`, which `user=#id` replaces
  (`UserTarget.Id`), and `compare`'s deprecated `{side}text`.
- **Fields that modify a case stay setters.** `compare`'s `{side}slots`, `{side}text-{slot}` and
  `{side}pst` are not exclusive with a title, an id or a revision: they override that side's
  content. They stay setters outside the group. The `at least one` check of `compare` becomes a
  finding of `Explain`.
- **`ParamMeta` stays one per wire parameter.** Everything that reads it (`ModuleMeta.request`,
  `BindingSupport.wireName`, `ClientLogin`, the oracle) is unchanged.

### The answers

- **`RevisionDelete(params)` answers with the ids of the case given.** It names revisions as
  `RevisionId`, deleted revisions and file versions as `Instant`, file archives as `FileArchiveId`
  and log entries as `LogId`. The `Long` exception in `docs/compatibility.md` goes. The generated
  class holds pairs, not the case, so the binding takes the case beside the other parameters, with
  each case naming its id type. How (a type member, a match type, the hand-written forms kept as
  thin wrappers or removed) is the builder's.
- **A recent change's `change`.** It is a hand-written field of `RecentChanges`. It reads `type`
  with `revid`, `old_revid` and `logid`, asks for `ids` and `loginfo` (`Fields.keyed`, as
  `actorById` reads two keys), and gives `Edit(rev, previous)`, `New(rev)`, `Log(id)`,
  `Categorize(…)` or `External(…)`. Each case carries what `ApiQueryRecentChanges::extractRowInfo`
  sends for that type, with `Option` only where the server can leave out a value it was asked for,
  such as a log entry whose action is hidden. `changetype` stays for a selection that wants only the
  kind, typed as an enum instead of a `String`.

### apidocs

- **`docs.json` gains a `groups` list per module:** the setter, the check (`only`, `max`,
  `conflict` or `least`), its argument position, the sum's type, and each case with its members
  (wire name to field with its kind and encoding, a fixed value, or a nested shared sum). A `least`
  entry has only its check and its parameters. A member's `ParamDoc` names its group. `DocsReader` and `DocsResource` change together, as the
  contract requires, and an unknown group or case name fails the read.
- **`Snippet`.** A request's pairs that match exactly one case are written as that one call:
  `EditParams(PageRef.Id(PageId(7)))`, `.diffto(DiffTo.Prev)`. Pairs that match no case, or that set
  two members of one group, stay `.param(…)` pairs, as a value a setter would change does today.
  `TypedSnippet` gets this through `paramsExpression`.
- **`Explain` gains findings from the groups:**
  - two members of one group: `Refused`, as MediaWiki's `invalidparammix`;
  - an `only` group with no member: `Refused` (`missingparam`);
  - a `least` set with no member: also `Refused`.

  A `conflict` group's check is `Warned`, because 1.43 does not make it; that is how `Explain`
  treats the other checks that differ across 1.43 to 1.47. The table's check column is what tells
  `Explain` which helper a group comes from.
- Layout, TypedBindings, `mwx` and the oracle work by wire name and need no change.

### Tests

- **`GeneratedSetBehaviours`.**
  - The width of `apply` counts an `only` group as one argument.
  - "The example sends every parameter" becomes "the examples together send every parameter, each
    member of a group in its own case's example". The generated `ParamsExample`s gain one example
    per case beyond the first.
- **Group setters.** A shared check runs each group setter twice with two cases and finds only the
  second case's members sent.
- **The codegen specs.** The goldens, `RendererSpec`, `DocsResourceSpec`, `ApiDocsSpec`,
  `SnippetSpec` and `ExplainSpec` gain a sample module with an `only` group, a `max` group, a
  `conflict` group, a `least` line, a shared sum, a nested shared sum, a member with its own kind
  and a fixed-value member.
- **The container.** `RevisionDeleteContainerSpec` and the oracle's `Seeder` run each `Items` case
  against the container, so the typed ids are checked against a real answer.

## Pull requests

1. **Recent changes' `change`, hand-written.** This changes nothing generated, so it can land first
   on its own.
2. **The mechanism and the first cases.** This is the table with the groups of the cases already
   decided (`revisiondelete`, `compare`, `diffto`) and the `title`/`pageid` groups, which give
   `PageRef` its first users. It also holds the codegen, `docs.json`, `Snippet`, `Explain`, the
   regenerated files and the call sites that stop compiling, with the typed `RevisionDelete`. The
   call sites are about 18 hand-written files that call `.pageid` or `EditParams().title`, plus
   `RevisionDelete`, its specs, the `Seeder` and the oversight bot.
3. **The other groups from the PHP list:** the rest of the table lines, the regenerated files and
   their call sites.

Pull requests 2 and 3 cannot be split into a generated half and a hand-written half: a removed
setter breaks the build between the two. The owner granted both the exception to "generated code in
a pull request of its own" on 2026-12-31, as for the earlier steps. Pull request 2 records it in
`CLAUDE.md`'s "Pull requests".

## Left out, with reasons (the `SumLeftOut` list)

- **`upload`'s `filekey`, `file` or `url` with `chunk`.** The hand-written upload flow, which handles
  chunks, the stash and the status checks, owns them. A sum here would be a design of its own.
- **`clientlogin`, `linkaccount` and `createaccount`'s `continue`, `returnurl` and
  `reauthenticate`.** These are steps of a flow that the hand-written `ClientLogin` drives. `Explain`
  reports a wrong mix.
- **`unique` with some `prop` values, `url` with `prop` (`langlinks`, `iwlinks`), `expandtemplates`'
  `prop` with `generatexml`.** These conflict on a value of a multi-valued parameter, or on a
  deprecated flag. In the bindings `prop` comes from the selection. `Explain` reports them.
- **`alldeletedrevisions`' `user` against `from`, `to`, `prefix` and `excludeuser`.** This is two
  modes of four optional parameters each. A sum would turn four setters into a case of four
  `Option` fields, which is harder to write. `Explain` reports a mix.
- **The packs (`wikibase`, `wikimedia`, `wikisource`).** Their help is not recorded. Their groups
  have to be read from each extension's PHP (`wbgetentities`' `ids` or `sites` with `titles`, for
  example), which is a later step of its own. The table already takes their module paths.

## Left to the builder

- The exact form of `PageRef.Title` with the form type classes, and the names of the setters and
  cases. A group's setter may take the name of a removed member, for example `mergehistory`'s
  `from`.
- How `RevisionDelete(params)` ties the answer's id type to the case.
- The ids of `oldimage` and their reading, from `RevDelOldFileList` (MediaWiki names old versions of
  a file by their archive name).
- Each recent-change case's fields, read from `ApiQueryRecentChanges` and `RecentChange`'s types.
- Where the three pairs that the help names, but whose PHP check is elsewhere, are checked, and
  whether that changes their line.
- The `docs.json` keys, within the contract above.

## Costs

- Every literal `title` or `pageid` call site changes: `EditParams(PageRef.Title(PageTitle("X")))`
  instead of `EditParams().title(PageTitle("X"))`. A short constructor may shorten it; that is the
  builder's call.
- The table is kept by hand, and the PHP is its only source. A MediaWiki that adds a check changes
  nothing until the table is read again. `SumParamsSpec` catches only what the help says.
- `docs.json` and the generated examples change in every module with a group, so pull requests 2
  and 3 are large in their generated part. That part is `linguist-generated`, so a review collapses
  it.
