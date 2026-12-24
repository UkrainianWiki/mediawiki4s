# The remaining id kinds

Date: 2026-12-24. Status: approved by the owner (2026-12-24) and built (plan
`docs/superpowers/plans/2026-12-24-remaining-ids.md`). The second step of the order the owner set in
the opaque-ids design (`2026-12-22-opaque-ids-design.md`, "Continuation: names, titles and sums"):
the id kinds the first round left as numbers, which `NameFilesSpec`'s `LeftOut` (request side) and
`IdKeyCheck.LeftOut` (response side) list.

## Intent

A recent change's, a block's, an AbuseFilter log entry's, an AbuseFilter filter's and a deleted
file's id are still `Long`s, so one can be passed where another is meant (an AbuseFilter log id
where a logging id is wanted, the mistake `LeftOut`'s reason already warns of) and the compiler
says nothing. Give each its opaque type, as `PageId` and the others have, on both sides of the
wire, and type the AbuseFilter log's `filter_id`, which is a local or a global filter.

## Goals

- Five opaque types over `Long` in `mediawiki4s-model`'s `id` package, each in #63's shape
  (`apply`, `.value`, a `CanEqual` given in its companion, printed as the number, read and written
  as the number through `core`'s `json.IdCodecs`, an `IdNumber` and a `ValueKind` given):

  | Type | Request parameters (`id-params.tsv`) | Response side |
  |---|---|---|
  | `RecentChangeId` | `abusefiltercheckmatch` `rcid`, `patrol` `rcid`, `tag` `rcid` | `RecentChanges.ids`' `rcid` |
  | `BlockId` | `block` `id`, `unblock` `id`, `query+blocks` `ids` | `UserBlock.id`, `BlockResult.Blocked.blockId` |
  | `AbuseLogId` | `query+abuselog` `logid`, `abuselogprivatedetails` `logid`, `abusefiltercheckmatch` `logid` | `AbuseLog.ids`' `id` |
  | `AbuseFilterId` | `query+abusefilters` `startid`, `endid` | inside `FilterRef` |
  | `FileArchiveId` | `undelete` `fileids` | none typed (no binding reads `filearchive`) |

  These are exactly `NameFilesSpec`'s twelve `LeftOut` entries, which leaves that table empty.
- `FilterRef`, a tagged sum in the Wikimedia pack's model (`wikimedia.model`):
  `Local(id: AbuseFilterId)` for a filter of this wiki and `Global(id: AbuseFilterId)` for a filter
  kept on the central wiki, written `global-{id}` by AbuseFilter
  (https://gerrit.wikimedia.org/r/plugins/gitiles/mediawiki/extensions/AbuseFilter/+/refs/heads/master/includes/Api/QueryAbuseLog.php).
  `AbuseLog.ids`' `filterId` becomes `Option[FilterRef]` (`None` where the server sends `""`, the
  reader not allowed to see the filter); a value that is neither form fails the decoding, naming
  the field. A global filter's number names a filter of the central wiki, not of the wiki asked:
  the tag is what keeps the two apart (the response-metadata design's "which wiki a value belongs
  to"). `FilterRef.wire` gives the form `aflfilter` takes, so a caller can pass it on.
- Everything that lists the id kinds gains the five: codegen's `IdKind` (so `IdKeys.Kinds` follows),
  `apidocs`' `IdType` (a docs resource naming a new type must read), `Snippet`'s `Kind(7)` literals
  and imports, `query.IdNumber`, `query.ValueKind`, `json.IdCodecs`.
- `id-keys.tsv` gains `query+recentchanges rcid RecentChangeId` and `query+abuselog id AbuseLogId`;
  `IdKeyCheck.LeftOut` keeps only Wikibase's string entity `id`.
- The call sites: the oversight bot's AbuseFilter log ids (`Finder`, `Ports.abuseLog`,
  `Vocabulary.abuseLog`, `FakeSite`) become `AbuseLogId`; any other forced edit is mechanical.
- CLAUDE.md "Pull requests" records the owner's exception for this pull request (generator,
  regenerated files and the call sites the new types force, in one pull request) and that it also
  holds the response side above, this design's whole scope; its module and
  layering paragraphs, `docs/compatibility.md` and CONTRIBUTING.md name the new types.

## Non-goals

- Wikibase entity ids (`Q42`, strings): with the names and titles step.
- The generated `aflfilter` setter stays `String` (a typed string parameter is the tagged-sums
  step's), and so do `revisiondelete`'s `ids`, whose kind depends on `type`.
- No dump table holds these ids (none of the 34 published tables has them), so `dumps` is untouched.

## Approaches

1. **The five types in `model`'s `id` package, `FilterRef` in the pack's model** (chosen). The
   generator keeps one package for every id type (`ScalaParam.IdPackage`), and CentralAuth's
   `GlobalUserId` is the precedent for an extension's id living there.
2. The AbuseFilter types in the Wikimedia pack. Keeps `model` free of AbuseFilter's names, but the
   generator would need a package per kind and `apidocs` (on `core` alone) could not name them.
3. `filterId` left a string, only `startid` and `endid` typed: the owner chose the tagged sum
   (2026-12-24), so a global filter's number is never taken for a local one.

One pull request for the five, as the owner decided, with the step-2 exception.

## Left to the builder

- Each type's scaladoc names its MediaWiki counterpart (`recentchanges.rc_id`, `block.bl_id`,
  `abuse_filter_log.afl_id`, `abuse_filter.af_id`, `filearchive.fa_id`).
- Whether `FilterRef` has an `of(text)` reader beside its decoder, for a caller that holds the wire
  form.
