# Response oracle: the small follow-ups (design, 18 December 2026)

A short design for the follow-ups the response oracle's pull request left open
([its design](2026-12-17-response-oracle-design.md), "Follow-ups"), in one pull request.

**Dropped from the batch:** a deleted revision with only its comment suppressed. The catalogue's
`DeletedPartsSuppressed` state (a deleted revision whose user and comment are suppressed) already
shows `alldeletedrevisions` omitting `comment` and `parsedcomment` to a sysop without `suppress`;
`OracleTable` has no entry for either key (its comment says the omissions are seen in
`DeletedPartsHidden` and `DeletedPartsSuppressed`), so there is nothing left to retire.

## Intent

The oracle accepts a few differences only because the catalogue cannot make the state that would
settle them, and a few small faults sit beside it. This batch seeds the one state stock MediaWiki
can make (an old file version hidden by revision deletion), replaces guesses with the PHP reason
where stock MediaWiki can never send a key (the search hit's redirect and section), and fixes the
small faults: a redundant parameter in the oversight bot, a fixture key the server never sends,
and the AbuseLog binding's reading of two values PHP writes in another type than the binding
expects. One fault found while planning is added: `RevisionDelete` misses the hidden flag of a
file version and of a log entry.

## The items

### 1. An old file version hidden by revision deletion

Two new states, each a file of two versions whose old version is hidden through `RevisionDelete`
with `type=oldimage` (its `ids` are the timestamps before the `!` of the version's archive name,
`RevDelFileList::doQuery`), its file, uploader and comment hidden as `DeletedPartsHidden` hides a
revision's parts:

- `OldVersionHidden`: hidden, not suppressed;
- `OldVersionSuppressed`: the same, suppressed. *(My call:)* it adds evidence the first cannot:
  `getInfo` sends `suppressed` beside a hidden flag only for a suppressed version, a key the oracle
  has never seen and no field of `ImageInfo` reads; and the sysop without `suppress` loses the
  uploader and comment only there (`File::userCan` with `deletedhistory` against
  `viewsuppressed`). It costs two uploads and one hiding by the admin, no anonymous edit.

What `ApiQueryImageInfo::getInfo` (REL1_43) sends for such a version, from the order of its code:

- `timestamp`, `size`, `width`, `height` and `html` (uploadwarning) are written before any check of
  visibility ("shown even if the file is revdelete'd"): still sent.
- `userhidden` and `commenthidden` are sent with their props to every reader; `user`, `userid`,
  `comment` and `parsedcomment` only to a reader `File::userCan` lets see them (the `revdelUser`
  option is the reader, `ApiQueryImageInfo::execute`).
- `filehidden` is sent with any prop; then the function returns early **for every reader**,
  the suppressor included (`elseif ( $file->isDeleted( File::DELETED_FILE ) ) return $vals`): no
  `canonicaltitle`, `url`, `descriptionurl`, `descriptionshorturl`, `thumburl`, `thumbwidth`,
  `thumbheight`, `sha1`, `metadata`, `commonmetadata`, `extmetadata`, `mime`, `mediatype`,
  `archivename` or `bitdepth`.
- No refusal: `execute` never fails a request for a hidden version, so `OracleRefusals` gains
  nothing; an anonymous reader gets rows with less in them.

What it retires from `OracleTable`'s `imageInfo` (19 entries), predicted from that order; the
first run's stale entries must be exactly these:

- presence not seeded: `filehidden`, `userhidden`, `commenthidden`;
- omission not seeded, "a file version whose file is missing": `sha1`, `mime`, `mediatype`,
  `bitdepth`, `commonmetadata`, `url` (the group keeps `timestamp`, `bytes`, `width`, `height`,
  which a hidden version still sends);
- omission not seeded, "uploader hidden … or file missing" and "comment hidden … or file
  missing": `user`, `userid`, `comment`, `parsedcomment` (both groups go);
- omission not seeded, "a file version whose file is hidden": `canonicaltitle`, `descriptionurl`
  (the group goes);
- omission not seeded, "a file whose thumbnail cannot be made": `thumburl`, `thumbwidth`,
  `thumbheight` (the group goes);
- omission not seeded, "without a short description URL": `descriptionshorturl`.

It stays: `extmetadata{}.value` and `{}.source` (a hidden row has no `extmetadata` map at all,
which says nothing of a value inside one), `anon` and `temp` (not seeded), the `uploadwarning`
none by value and the unread keys. It adds one entry: `suppressed`, unread ("no field of the
binding reads it"). A typed `ImageInfo.suppressed` would need `Gate.Always` (the key comes with
`filehidden` under any prop) and is left to a later binding change.

The scaladoc of `ImageInfo.userhidden`, `commenthidden` and `filehidden` says "suppressed"; the
server sends them for any hidden part, so it is reworded to "hidden (revision deletion, suppressed
or not)".

### 2. Search hits through a redirect or in a section

Not seeded: stock MediaWiki never sends them. `ApiQuerySearch::getSearchResultData` writes
`redirecttitle` and `redirectsnippet` only when `getRedirectTitle()` is not null, and
`sectiontitle` and `sectionsnippet` only when `getSectionTitle()` is not null. Every stock database
engine (`SearchSqlite`, the container's, `SearchMySQL`, `SearchPostgres`) answers a
`SqlSearchResultSet` of `SqlSearchResult`s, and a near match is a `RevisionSearchResult`
(`SearchNearMatchResultSet`); both take the two methods from `RevisionSearchResultTrait`, which
returns null, and no class of MediaWiki core REL1_43 overrides them. Only an engine with its own
result class fills them (CirrusSearch). The four `PresenceNotSeeded` entries stay, their state
named precisely: "a hit through a redirect (or in a section) from an engine that reports it, such
as CirrusSearch: the stock database engines never do (`SqlSearchResult`, through
`RevisionSearchResultTrait::getRedirectTitle` / `getSectionTitle`, returns null)". Nothing is
seeded, so the anonymous-edit budget and the search-index wait are untouched.

### 3. The oversight bot's redundant `slots`

Since #31, `AllDeletedRevisions.apply` adds `adrslots=main` itself (`BindingSupport.mainSlot`)
when the selection asks for `content` and the params name no slots. Both call sites ask for it:
`WikiSiteReader.deleted` selects `ArchiveFields`, which holds `Revisions.content`, and
`OversightContainerSpec` selects `Revisions.texthidden`, gated on `content`. So removing
`.slots(AllDeletedRevisionsParams.Slots.Main)` from both sends the same parameters, and
`WikiPortsSpec`'s `deletedProps` (`adrprop`, `adrslots=main`, `adrlimit=max`, compared as a map by
`ScriptedBackend`) holds unchanged.

### 4. The imageinfo fixture's `"archivename": null`

`getInfo` writes `archivename` only for an old version (`$archive && $file->isOld()`) and never
writes null. `core/src/test/resources/imageinfo/basic.json` describes a current version, so the key
goes. Only `ImageInfoSpec` reads the fixture (through its `first` helper); its test "give None,
never a sentinel, for what the server leaves out" still reads `archivename` as `None`, now for the
reason the server gives.

### 5. AbuseLog: `[]` and REL1_43's `revid`

Read in AbuseFilter's `QueryAbuseLog::execute` on master (`86b31a6`) and REL1_43 (`95a7be2`):

- **An entry row is never `[]`.** Each entry starts as `[]` and gets string keys only; it is added
  only `if ( $entry )`, so an entry without keys is dropped and every sent row is an object.
- **`details` is `[]` when there is nothing to show.** It is set to `[]` and replaced by
  `VariablesManager::exportAllVars` (a map of variable names) only when the reader may see the
  filter's details and its protected variables. Under `formatversion=2` an empty PHP array without
  a type is written `[]`, a non-empty map `{…}`. The binding reads `details` as `ujson.Value`,
  so `[]` is a value, not none: it decodes, but a caller gets an array for "nothing" and an object
  otherwise, and `details.obj` throws on the first. **Fix:** `details` becomes a `ujson.Obj`, `[]`
  read as an empty object (the rule of `BindingSupport.answerObjectOf`), anything else that is not
  an object failing the decode.
- **REL1_43 sends `revid: ""`** to a reader who may not see the filter's details
  (`$entry['revid'] = $canSeeDetails ? (int)$row->afl_rev_id : ''`); master sends the number or
  leaves the key out. The binding's `optional[Long]` fails on `""`, so a REL1_43 wiki's reader
  without the right fails the whole page of entries. **Fix:** `""` read as `None`, as `filter_id`'s
  `""` is. *(Scope:)* this was not among the follow-ups; it is the same binding, the same spec and a
  one-line reader, and a decode failure.

### 6. `RevisionDelete`'s hidden flag of a file version or a log entry (found while planning)

`RevDelItem.textHidden` is documented as "the item's text (or file) is hidden now", but
`RevisionDelete` reads only `texthidden`, which `RevDelRevisionItem::getApiData` and
`RevDelArchiveItem` send. A file version answers `contenthidden` (`RevDelFileItem::getApiData`,
`RevDelArchivedFileItem::getApiData`) and a log entry `actionhidden` (`RevDelLogItem::getApiData`),
so for item 1's own hiding, and for any log entry, `textHidden` reads `false` when the content was
hidden. **Fix:** `textHidden` is `texthidden`, `contenthidden` or `actionhidden`, whichever the
item's type sends; the scaladoc names the three. *(Scope:)* added; it can be dropped without
touching the other items (item 1's seeding checks only `ok`).

## Approaches

- Item 1: one hidden state only (cheaper, but `suppressed` stays unseen and unread without anyone
  knowing) or both. **Both.**
- Item 1, the unread `suppressed`: a typed `ImageInfo.suppressed` now (a public field, outside the
  approved batch) or an `Unread` entry. **The entry.**
- Item 2: seed a redirect and a section anyway (the keys would still never come), or name the
  reason. **The reason.**
- Item 5, `details`: keep `ujson.Value` and document `[]`, or normalise to an object. **An
  object**, as `compare` and `expandtemplates` were normalised.

## Non-goals

- The cross-version scan (the oracle run across MediaWiki versions): a separate design.
- A typed `ImageInfo.suppressed`; temporary accounts; a file uploaded by an IP address (`anon`).
- Old versions of a deleted file (`filearchive`), which `imageinfo` does not list.
- The generated set: nothing under `snapshots/` or a `generated/` folder changes.

## Left to the builder

The file names of the new states, the fixtures' names and contents (sanitised, `Example…`
accounts), the test names.
