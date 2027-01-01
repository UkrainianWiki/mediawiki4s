# An editor for monument lists: a gadget and a site (design, 26 December 2026)

**Status:** approved by the owner, 26 December 2026. The plan for stage 1 is in
[docs/superpowers/plans/2026-12-26-monument-lists-editor.md](../plans/2026-12-26-monument-lists-editor.md). The tools for
sections have [a design of their own](2026-12-28-lists-section-tools-design.md). Points marked **(my call)** were
decided by the writer of this document and not by the owner.

## Intent

The lists of Wiki Loves Monuments (WLM) and Wiki Loves Earth (WLE) are wiki pages of row templates, and
today they are edited as wikitext. The owner finds that very tedious, down to typing into template fields.
The work around an edit is tedious too: a ministry's order names dozens of monuments spread over many
pages, each must be found, given its number and its reference, and often corrected on Wikidata as well.

The editor is for the people who already keep these lists. It starts with Ukraine, and should be useful to
the national team of any country whose lists have the same shape.

## What the owner decided

- A user interface in Vue with Wikimedia Codex, for the lists on the wiki and the matching Wikidata
  properties.
- It is for the lists' editors, not for readers.
- Both a gadget and an app.
- The app is a site on Toolforge, not a program that people install.
- The tool should be useful for any national team, with the monuments database (ErfgoedBot) looked at for how.
- The state register (e-Pamiatka) and the primary documents should be mapped to the lists.
- Addresses on renamed streets should be updated in the lists.
- Updates of this kind go in bulk, in three steps for any source: add data, reconcile, apply.
- The matching is to be planned well, with a cross-check by several databases.
- Showing the first version to the regular editors and putting the script on the wiki is arranged by the owner and
  the team, not by this project.

## Goals, in this order

1. Nobody has to touch wikitext to change, add, move or remove a row.
2. An order, or any other data about many monuments, is added, reconciled and applied as one task over all lists.
3. A row, its Wikidata item, its record in the state register and the documents behind it are seen side by
   side, and a value is taken from one to another with one click.
4. A country's lists are added by configuration, without code. A state register is an adapter in code, and
   optional.

## Non-goals

- A viewer, a map for the public or contest statistics. They exist:
  [wlmua.toolforge.org](https://wlmua.toolforge.org/), [Monumental](https://monumental.toolforge.org/),
  [the WLM map](https://maps.wikilovesmonuments.org/). The editor links to them.
- Replacing the lists by Wikidata, or generating lists from it.
- Unattended edits. Bots already fill photos and scores.
- The four sources of the monuments database that are Wikidata queries and not wiki pages.
- Rewriting the row templates.

## Anti-goals

- An edit that changes anything the person did not change: the order of fields, spaces, comments, or a field
  the editor does not know.
- A value copied from a register or from Wikidata without a person having approved it, alone or in a group whose
  changes were all shown.
- Losing work in an edit conflict.
- An editor that works only for Ukraine because its field names are in the code.

## What was found

Measured on 2026-12-26 over all current Ukrainian lists, unless said otherwise.

**The lists.** WLM: 1,560 pages with 116,192 rows (without the commented-out ones), the median page 33 rows and the largest 592; 65 pages are
over 200 KB. WLE: 90 pages with 9,206 rows. 344 ids stand in two or more rows, some on purpose.

**Who edits, and what.** From the full history of all 4,362 pages (former lists among them), 119,668 revisions
since March 2012: people made 49,814 edits that touched WLM rows, from 794 accounts. Left out are accounts with "bot"
in the name, those that are or were in the wiki's group of bots, and edits tagged as made with AutoWikiBrowser or
QuickCategories. In a year between 31% and 60% of the edits change one row and 14% to 38% change five or more. Yearly editors
fell from 178 in 2012 to 44 in 2026, and since 2022 one account makes 55% to 69% of the edits, by hand in the wiki's own
wikitext editor. The fields edited most often are the name, photo, address, gallery, year, settlement, reference and protection number. Since 2025 the reference is changed in more
rows than any other field. WLE rows had 8,604 edits from 262 accounts, and 12 people edited them in 2026.

**Wikidata.** 115,695 WLM rows name an item that carries the row's id (P2186, written with the prefix `UA-`),
412 rows have no item and 28 ids differ. The photo differs in 3,317 rows and is only in the list in 2,292.
Only Wikidata has coordinates in 4,552 rows, only the list in 1,962, and in 289 they are over 500 m apart. Of
the WLE rows 62% have an item, and almost none of those items has the id.

**Other countries.** The [monuments database](https://commons.wikimedia.org/wiki/Commons:Monuments_database)
has a configuration for each national list
([source](https://github.com/wikimedia/labs-tools-heritage/tree/master/erfgoedbot/monuments_config), MIT
licence, as of December 2026): 118 sources, 114 of them wiki lists, about 104 countries, 34 languages. It
names the row and header template, the id field or fields, the namespaces and the meaning of most fields. A
sample of up to eight pages from each found rows in 104 of them (76,022 rows), 93 of those edited in 2026. In
23 a row is mostly written on one line, in 47 the pages use parameters that the configuration lacks, and in 7
sources the id is made of several fields. Ukraine's WLE lists are not in it.

**The documents.** [wlmua.toolforge.org](https://wlmua.toolforge.org/?section=documents) has 768 legal
documents, taken from the lists of documents in the
[Ukrainian Wikisource](https://uk.wikisource.org/wiki/Вікіджерела:Вікіджерела_люблять_пам'ятки/Список_документів),
each with the monuments that cite it, and 269 inventory documents. It has search by name, address, id and
protection number over all lists. No API of it was found, and its `robots.txt` is Toolforge's default, which
refuses crawlers. The WLM lists cite 232 different ministry orders by `{{нмку2|…}}`.

**The state register.** An export of [e-Pamiatka](https://arches.e-pamiatka.gov.ua/) of about September 2026 has
102,666 records, nearly all with a point; 68,827 have something in the number field, 25,689 of them a full
number (`2092-ІФ`). Mapped to the 116,192 WLM rows by region, number, place, name, street and house, one to one:

| | records |
|---|---|
| number, place and name agree | 33,682 |
| place, street with house, and name agree, no number | 3,231 |
| two of the three agree | 12,824 |
| several rows fit, or several records claim one row | 20,673 |
| weak or no match | 32,256 |

So 49,737 rows (43 %) have one matching record, and 32,716 of them, now without coordinates, could gain a point. Two
checks. Where number, place and name agree and both sides have a point, 96 % lie within 1 km (10,208 of 10,624);
67 lie over 5 km apart, so one of the two is wrong there. With all numbers hidden, on 2,500 records whose full
number gives the row, the matcher still chose the right row in 1,228 of the 1,286 cases that it took for good
(95 %): without a number a match is a proposal, never a fact. The register's own points have mistakes: 214
records share one point in Kyiv. The records also name the decisions behind them (number, date, issuer).

**The documents against the lists.** The Wikisource catalogue behind the viewer has 766 documents, 679 with a file and
29 with a text page, so most must be read from scans or PDFs. The WLM lists cite 345 documents by a template; 273 of these are in
the catalogue by number and year (36,954 of the 43,315 citations). 493 documents of the catalogue are cited by no
row; many add monuments to the register or to the lists of newly found ones, refuse them or take them out. In
the one document compared, the viewer's 125 monuments are exactly the rows that cite it, so its links come from
the lists and are no second witness.

**Its licence.** The footer of [e-pamiatka.gov.ua](https://e-pamiatka.gov.ua/) says that all content is available
under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/deed.uk) unless stated otherwise, and that a link
naming the source is required. The site's pages of rules and help add nothing on reuse. The `arches.` address,
where the records are read, states no licence of its own.

**What a wiki and a site allow.** The Ukrainian Wikipedia's
[gadget definitions](https://uk.wikipedia.org/wiki/MediaWiki:Gadgets-definition) already have at least seven
gadgets on `vue` and `@wikimedia/codex`. The API answers a cross-site request with `crossorigin`, and Meta's
OAuth 2 token address one from any site (both asked with a preflight request only; no sign-in was tried).

**Existing editors.** The Russian Wikivoyage's
[CulturalHeritageListingEditor](https://ru.wikivoyage.org/wiki/MediaWiki:Gadget-CulturalHeritageListingEditor.js)
is a form for one row. AddCommonsCatLinks, a user script, adds photos and categories to registers and has an
unverified entry for the Ukrainian template. Neither covers many rows, documents or Wikidata.

## Approaches

**How the gadget and the app relate.**

1. **One editor, two shells, chosen.** The owner asked for both; one package with thin shells is my call. The
   table, the forms, the checks and the change to the wikitext are one TypeScript package. The gadget gives it
   the page it is on; the site gives it any list and adds what needs all lists at once. The cost is that the
   package may not rely on either surrounding.
2. **A gadget only.** Nothing to host, but a search over 1,650 pages, matching an order and a copy of a state
   register do not fit in a browser tab.
3. **A site only.** One thing to build, but people would have to leave the page they are looking at, and the
   one-row corrections, a third or more of each year's edits, would gain least.

**Where the site is run.** The owner chose Toolforge over a program on the editor's computer: nothing to
install, and one copy of the lists for all. The price is upkeep, and a consumer registered on Meta.

**Which code changes the wikitext.**

1. **TypeScript in the browser, chosen (my call).** The gadget has no server, so this code must exist anyway.
2. **The Scala parser behind the site.** It is the better parser, but it would leave two pieces of code that
   write lists. It is used instead to test the TypeScript one.

**How a country is described.**

1. **The monuments database's configuration with a small file of ours beside it, chosen (my call).** National
   teams keep the first already.
2. **A format of our own.** Free of the other's gaps, but nobody would fill it in for 104 countries.
3. **TemplateData alone.** It has labels and types, but not which field is the id or the latitude.

**The site and wlmua.toolforge.org.** They stay two tools **(my call)**: that one is a reference for readers of
one country, this one an editor for any. Each links to the other's page for a monument, and its document links
are reused if its maintainer gives an export. If its maintainer would rather have one site, that is worth
talking about before stage 2; stage 1 does not depend on it.

## The parts

| part | what it is | stage |
|---|---|---|
| `apps/monument-lists/editor` | the npm package: reading and changing rows, fields, checks, the Vue components | 1 |
| `apps/monument-lists/gadget` | the shell for a wiki page, built into the files of a gadget | 1 |
| `apps/monument-lists/config` | the countries' files | 1 |
| `apps/monument-lists/site` | the shell for the site | 2 |
| `apps/monument-lists/server` | Scala, unpublished: the copy of all lists, search, matching, documents | 2 |

The names are my call. The npm side follows `bots/metrics/web`: Vue 3, Codex, Vite, TypeScript, vitest,
MediaWiki's form of texts (`{{PLURAL:$1|…}}`), read by `editor/i18n/messages.ts`, with the interface in English and Ukrainian first.

## The editor

```
 Kyiv oblast / Bila Tserkva                    [Search rows…]  [Only with problems]   3 changes  [Review]
 ─────────────────────────────────────────────────────────────────────────────────────────────
  ID            Photo   Name                    Address            Number      Reference      Coord.  WD
  32-103-0001   [img]   House of merchants      Soborna Sq, 3      118-Кв      order 630/2020   ✓      ✓
▸ 32-103-0002   [ + ]   Winter church           Hoholia St, 10    [241-Кв_]    + add            –      ≠
  32-103-0003   [img]   Post station            Shevchenka, 164    ⚠ used in 32-103-0044         ✓      ✓
```

- **Two ways to edit:** a click on a cell edits it in place, and a button of the row opens a form with every
  field, in the order in which the lists' wikitext has them. On a narrow screen only the form is used, with the rows as a list.
- **What people edit** was counted in 40,470 edits of the WLM lists by 762 editors (bots left out as above, and reverts; each editor weighing the same, a share of their edits):
  the photo 52%, the name 27%, the address 16%, coordinates 10%, the settlement 8%, the gallery and the year 7% each, the protection
  number 2%, the kind 1%. By edits alone the gallery is in 24%, and 72% of the edits of one row change one field. So a photo is
  searched for in its cell and the gallery is a column. For that column the one of Wikidata's items is past the edge of a 1280 px screen
  on 133 more of 1,560 lists.
- **Fields know their kind:** a photo is picked from the Commons files that carry the id; coordinates are typed,
  pasted in the usual forms or set on a small map; a type is chosen from a list; a settlement suggests
  articles; a reference is picked by the document's number and becomes the template the lists use
  (`{{нмку2|630-2020}}`). The documents to pick from are read live from where the country's file says,
  for Ukraine the template [Шаблон:Нмку](https://uk.wikipedia.org/wiki/Шаблон:Нмку), which holds 429 orders with their titles; a number that is not there can be
  typed, with a warning, since its reference would come out empty. A field of unknown kind is a plain text field
  and shows its wikitext.
- **Many rows at once:** rows are ticked and one field set in all of them; a column can be pasted from a
  spreadsheet, and the pairs of row and value are shown before they are taken. Ticks are carried over a save by an id that stands once.
- **Broken markup** is named with the very piece that is wrong, marked in the row's wikitext, and "Fix…" offers the fixes that hold when
  the whole page is read again, each with what it would lose. A broken row can otherwise be changed only as wikitext. The signs are in
  [the app's README](../../../apps/monument-lists/README.md#finding-broken-rows); how lists break and are mended today is in
  [the note on their markup](../../research/2026-12-26-monument-list-markup.md).
- **Rows:** add, duplicate, move within a page and delete. A new row goes after the selected one, or at the end
  of the table in view when none is selected **(my call)**; a page's tables and headings are shown, so that it is
  clear where that is.
- **A new id** is one above the highest used with its prefix and in its series; gaps are left alone and the
  id of a removed row is never given again **(my call)**.
  Used means on any list, looked up by the wiki's own search in stage 1 and in the site's copy from stage 2, and
  on Commons, where photos may carry the id of a row since removed. The search lags behind the newest edits, so
  the number is a proposal and is checked again just before the save.
  The series are the lists' own: of the WLM rows 113,744 have a running number below 5000 and 2,992 one from 9001 on, given to
  complexes and to rows that editors added; of the 9,197 WLE ids all but 22 are from 5001 to 8999. A new WLM row gets the ordinary series unless the
  person picks the other.
- **Changing or removing an id that a row had** warns at once and shows where the old id is used: photos and categories on Commons,
  local files of the wiki, other lists, and the row's Wikidata item. (On 2026-12-26 Commons had some 491,000 files and 35,000
  categories with the Ukrainian monument template
  ([Monument Ukraine](https://commons.wikimedia.org/wiki/Template:Monument_Ukraine), counted by the wikis' search), and the Ukrainian Wikipedia 1,357 local files.) Once the list is saved, the
  editor offers to change the id in those files and categories, and the person selects which. The photos' ids are not consistent
  either: some have the new id already, some have both, and some have the old one by mistake. So they are shown as thumbnails with
  their title, categories and distance from the row's point, in groups: **likely this monument** (the row's own photo, or in the row's
  Commons category), ticked, unless another row still has the old id; **not known** and **speaks against it** (in another row's category, or
  too far from it), not ticked; and those that have the new id already or both, shown apart, where the old one
  can be taken out. A group can be ticked at once, and a photo of another monument given that one's id **(my call)**. Each page is
  an edit of the person's own account, at a gentle pace, only the id in the template changed; it can be stopped, says
  what was not done, and goes on from there later. When there are over 200, none is edited here and all are given as a list for a bot **(my call)**.
  The Wikidata item is shown with the value to change, by hand until stage 4.
  As built (2026-12-27): a photo inside the sight's border is likely this monument too, by the rule below; the ids are those that the save itself changed; an id removed with its row only has its pages
  shown; nothing is ticked either when another list has the old id. A category or a photo that another row names too is a sign neither for nor against: without another sign for it,
  the photo is not known; a sign against from elsewhere (another row's own category, too far) still wins.
  An approval is for one page and one new id: once a save changes that id again, the pages still waiting for it are taken out, told, and offered anew. The rest is in
  [DECISIONS.md](../../../apps/monument-lists/DECISIONS.md#photos-of-a-changed-id).
- **How far is too far** depends on the size of the sight. Where [OpenStreetMap](https://www.openstreetmap.org/copyright) (ODbL) has its
  border, a photo is measured from the border: over 200 m outside speaks against, inside speaks for a sight whose border holds no
  other row's point. Else from the row's point: 1 km, plus the radius of a circle of the row's area where the row gives one
  **(my call, to be tried on real photos)**. Asked on 2026-12-26, 1,197 of the 9,206 WLE rows and 494 WLM rows have an item with a border there,
  and 174 more WLE names are equal to a name on the map; 8,975 WLE rows give an area, whose circle has a radius of 198 m at the
  median and over 1 km for 12%. The borders come by Wikidata item from Wikimedia's own
  [map server](https://www.mediawiki.org/wiki/Help:Extension:Kartographer), which answers a wiki's page, so the script asks no
  outside service; it limits requests, so a border is asked for the row at hand only. From stage 2 the row's map shows it, read only: borders are
  detailed, so nobody draws or changes one here, a wrong or missing one is mended in OpenStreetMap, to which the map links. The outline is
  drawn exactly as received, every point of it at every zoom, since places are told by it: speed is the map component's work, and the
  component's own simplifying of lines, which some have on by default, is turned off. A row's point outside its
  own border is a warning, and the matching of stage 3 uses borders for places without an address.
- **The exact border is OpenStreetMap's own.** The map server's is not quite it: of seven protected areas compared on 2026-12-26, each came with
  fewer points (177 of 234, 355 of 555), mostly within 0.3 m of the original but up to 14.7 m off at single points. So the site
  (stage 2) keeps the borders of the sights from OpenStreetMap whole and shows those. The script on the wiki may not send its reader's
  address to an outside service without asking, so where it shows a border it is the map server's, said to be slightly simplified, with a link to the original;
  whether the server can be asked for the whole one is tried when this is built.
- **A move to another page** is two edits, so it comes with the site, which first adds the row, then removes it, and
  says so when the second did not succeed.
- **Checks:** an id missing, of the wrong form or used twice, a number used twice (in stage 1 on the page, from
  stage 2 over all lists), coordinates outside the
  country, a file that does not exist, a value that would break the row. All are warnings, since legitimate
  duplicates exist, but for the last, which stops the save **(my call)**: unbalanced brackets, a bare `|`, a line that
  would be read as a heading, or a row's or a header's template inside a value.
- **Before saving** the changes are listed by row and field, old and new, with a proposed edit summary, and below them the wikitext
  difference as the wiki draws it, shown unless the person switches it off (the browser remembers). Only then is the page saved, as one edit **(my call)**.
- **The text to save is compared with what was meant** by code that shares nothing with the code that makes the changes; at any
  other difference the save is refused and the place named.
- **Its edits are recognisable:** each summary ends with a hashtag and, once the tool has a page, a link to it, apart from the
  text that the person may change; a change tag, where the wiki has one, never stops a save. The hashtag proposed is `#monumentlists`, for the owner to confirm.
- **A save whose answer is lost** is looked for on the page. It counts as arrived only when everything that was sent stands there;
  else the person is told that it is not known, nothing is dropped, and saving again takes a tick. A doubled row is worse than one more click.
- **Unsaved changes** are kept in the browser per page until saved or dropped, unfinished wikitext too. What the browser holds and this
  version cannot read is left there and offered as text. Of one page in two tabs the later writes; the changes of the other are set apart and told.

### Changing the wikitext

A page is read into spans: rows, their parameters, and everything else as it stands. A change replaces only the
span of the value. A new parameter is written in the layout of its row, on its own line or on the same one, at
the place the country's order of fields gives. Rows in comments and `nowiki` are not rows. A row that cannot be
read safely is shown but can only be edited as wikitext, and does not stop the rest of the page.

Tested so that this can be trusted:

- reading and writing back any page without a change gives the same bytes, over all 1,650 Ukrainian lists and
  the sampled pages of the other countries (709 pages of 107 sources);
- the rows and values equal those of `mediawiki4s-wikitext` on the same pages, or, until that module has landed,
  those of MediaWiki's own preprocessor, which the parser's work has already used on these lists. Only reading is
  compared: the parser adds a new parameter at the end, and this editor at its place;
- for random changes, everything outside the changed values is byte for byte the same in the text sent.
  (The wiki itself trims the end of a page and expands signatures when it saves.)

The first two run on demand over pages in a cache folder, and a small made-up set runs in CI.

### Edit conflicts

Just before a save the editor asks for the page's newest revision. If it is not the one that was read, even
when the later edit is the person's own from another tab, the page is read again and each change is carried to its
row there, when the old value is still what the person saw. What cannot be carried so is shown one at a time: the person's
value, the page's now and the one that was read, with nothing chosen beforehand; several can be answered together only where the page has the same value in
all. Where the row is not certain, those it may be stand side by side with what differs marked, "none of these" among the answers. The
changes are then shown for review once more. While such questions wait, a broken row can be mended only so that the other rows stay where they are.

A row is found by its id and confirmed by its other values, since ids are corrected, exchanged, shared (`S/N` on many
rows) and used again. A doubtful pairing is a question to the person and never taken: no other value is shared; at
most a third of four or more values agree; a row with another id fits better; an id stands in several rows and under half of the values
agree; the row cannot be read safely any more. A row that somebody changed is not deleted without a question, a
deletion whose row is not found is told, and what depends on a change that waits, such as an id not yet freed, waits
with it. Among tables with equal headings the one that holds the old table's rows is taken.

**When the id itself was changed** by somebody else, the row is found by its previous id: the old id is gone, and a row with an id new to
the page keeps at least three quarters of the other filled values and three of them, at least one of them its own (a name, an address, a coordinate) and not
shared with its neighbours. The lists' history bears this out. Of 119,668 saved versions 3,610 take an id off a page and put another on
it. In a sample of 649 such edits with at most five ids gone, 1,123 ids went; for 309 a new row clearly
carried the old one on with at least two thirds of its values, and only for 232 of these with all of them. The rest were empty rows,
deletions and other monuments. Tried on real pages with the id and up to two other fields changed, the row was followed
in 98%, 98% and 78% and else asked about, never wrongly. The threshold is for the opposite case, a new monument written over a copy of
the old row under a new id: it was taken for the old one in 2.7% at three quarters and 9% at two thirds.

**The versions in between are used too.** When several were saved since the page was read, rows are followed from each to the next,
where the steps are smaller than from the first to the last, and an id that left the page and came back later on
another monument is seen as such. When only one version was saved since the page was read, there is none in between and this adds nothing; over 50 are not fetched, and the first is compared with the last. Where the
steps and the two ends disagree, the person is asked, with the rows that either gives. In a test full of ids used again and pages emptied and restored
a change reached a wrong row in about a sixth of the cases in which it did without the versions. When the pages differ so much that the comparison would take too long, the versions are left out, and the
screen says so.

**A known limit:** when somebody deletes a monument and gives its id to another one that resembles it, such as one in
the same settlement with the same kind and dates, a change to the first may reach the second. In a test on real pages where the id was
reused on purpose for a copy of a neighbouring row, this happened in 13 of 565 WLM, 3 of 252 WLE and 167 of 2,182 other rows. The review before the
save shows the row's name, so it can be seen. With ordinary edits by the other person (values
changed, rows added and removed) on made-up short pages, some 284,000 changes in each of two runs: 2 and 8 reached a wrong row when the versions in between were
known, rows whose id is a placeholder such as `S/N`, and 22 and 32 when they were not, and at most about 1% were asked about without need. Both numbers were 30 and 112 as long as a town on one row
alone counted as that row's own value; fields whose values are common by nature (a place, a kind) never do now.

The save itself names its base revision. MediaWiki merges edits to different parts silently, so an edit made in
the second between the question and the save may be merged unseen; that is accepted **(my call)**, and the page
is read again after the save, with its checks.

## The countries' files

The tool takes the monuments database's file for the templates, the id, the namespaces and the meaning of the
fields, copied at a build with its commit noted, so that a change there never reaches editors unseen. The file
beside it, optional, adds what is missing: labels, the kind of each field, allowed values, the order of fields,
the form of an id and the prefix it has on Wikidata, the templates for references, the country's bounds, and
where its register's records are. TemplateData fills in labels when there are none.

With only the database's file a country gets the table, the form and the checks on ids and coordinates. Ukraine
has two full files, WLM and WLE. The second needs both parts written by us; offering it to the monuments
database is a separate step for the owner.

**Another country in stage 1 (my call):** one with one-line rows is set up and tried on a copy of its pages, to
prove goal 4 before the format settles. No gadget is offered to another wiki before its community asks.

## The gadget

It adds an "Edit the list" button to pages that hold the country's row template, and loads the editor only on a
click. It saves with the reader's own session through `mediawiki.api`, so blocks, protection, filters and
captchas apply as always, and their messages are shown. `vue` and `@wikimedia/codex` come from the wiki, so the
package uses only what the wiki's version has.

It is first a user script that a few editors load. Making it a gadget is a decision of the wiki's community and
is done by an interface administrator there: this project writes the files, and posts nothing.

## The site

- **Its copy of the lists** is filled from the API and kept current from the recent changes. It is only for
  searching and matching: before an edit the page is always read from the wiki.
- **Signing in** is OAuth 2 with PKCE as a public client. The browser holds the token and saves to the wikis
  itself; the server never sees it **(my call)**. This needs a consumer registered on Meta by the owner, for
  this site's address, with the right to edit existing pages, create pages and edit Wikidata. If the browser way
  fails when tried, the server keeps the session instead.
- **Without signing in** everything can be read and prepared, and nothing saved.
- **The server** asks Wikimedia with the project's User-Agent, and keeps no names of editors.

### Add data, reconcile, apply

Every bulk update goes the same way, whatever it comes from: an order, a pasted or opened table, the state
register, renamed streets, Wikidata. A **source** only has to give records with named fields; the rest is shared.

1. **Add data.** A source is chosen, or a table pasted from a spreadsheet, a PDF or a web page. Its columns are mapped
   to the lists' fields once and remembered. What the data is said to prove (a document and its date) is kept with it.
2. **Reconcile.** First the records are matched with rows (below): found, several possible, not found. Then the values
   of each matched pair are compared: the same, empty in the list, different, and rows of the lists that the data
   lacks where it claims to be complete. The person works through **groups**, not single cells: "fill 38 empty numbers",
   "the street changed the same way in 24 rows", "12 names differ". A group is opened, single rows are taken out
   of it, and the rest approved together. Uncertain matches and values that would replace another are never in a
   group approved with one click before they have been opened **(my call)**.
3. **Apply.** The approved changes are put together by page, one edit a page, with the wikitext difference at hand and one
   summary that names the source. The saves go one after another, at a pace the wiki allows, and can be paused and
   stopped. A page that somebody has changed meanwhile goes through "Edit conflicts" above; it is held back and does
   not stop the others. At the end stands what was saved, held back and refused, and the saved edits of the run can be
   undone together, by new edits, where nobody has edited since.

A run is kept in the browser **(my call)**, so that a long one can be finished another day; sharing it between people is
left out. The edits are the person's own. Whether runs of many pages need a bot account is for the wiki's
community, and the pace and the largest run are settings, low at first.

Records without a row become new rows, on the page the place belongs to and with the next free id.

Reading scanned documents is left out; the text must be there to paste.

### Matching has a design of its own

The owner asked for the matching to be planned well, with a cross-check against several databases. So stage 3 starts
with a design of its own, written from a trial on real orders, and this document fixes only its frame:

- **One tested part** serves both the orders and the register: it finds candidates widely, compares field by field
  with reasons for and against, and solves a document's lines together.
- **Sources that agree count once when one is copied from the other.** Wikidata and the monuments database are
  mostly copies of the lists; the register, the orders and the places of Commons photos are not.
- **The place comes first,** and is mostly solved: [scalawiki](https://github.com/UkrainianWiki/scalawiki) has
  `Country.byIdAndName` and `MonumentDB.placeByMonumentId` (the settlement from an id's prefix, a name and a type,
  in the old codes, KOATUU), `KatotthResolver` (the list's title and the old code to today's district and community,
  KATOTTH, with renamed settlements and same-named communities told apart) and both codifiers as files. On
  115,683 monuments it leaves none with a valid id prefix without at least a district. What is missing is a
  place from the free text of an order, without an id.
- **Renamed streets** come from [OpenStreetMap](https://www.openstreetmap.org/copyright) (ODbL): asked on 2026-12-26, it
  had 84,601 road segments in Ukraine with a former name, 35,960 different pairs of an old and a new one. They are
  used to compare addresses, not copied into the lists. [data.gov.ua](https://data.gov.ua/) has no national list that
  was found: of 57 street and address tables of single communities that could be read, 3 had a column of former
  names or addresses. The lists' own history may add pairs.
- **Buildings** come from OpenStreetMap too, and narrow the search by distance. A first try on five towns (Poltava,
  Bila Tserkva, Chernivtsi, Nizhyn, Ostroh), with a rough comparison of names: of 1,272 rows with a street and a
  number, 586 (46%) were found as a building, and for most of the others only the street. Of 473 found that have a
  point in the list, 347 are within 50 m of it, 71 within 50 to 200 m and 55 further. Over all lists about 24,800 rows
  have such an address, some 8,400 of them without coordinates; mounds, graves and the like have none.
  A point found so is a proposal, with its distance and source shown; whether many may be added to the lists
  under ODbL is to be settled there.
- **The test set is the editors' own work:** about 33,000 references to ministry orders in the lists. An order is matched
  against the rows as they were before the edit that cited it, and compared with what the editor chose. A wrong
  match counts as much worse than a missed one.
- **Former ids.** The lists' history gives the ids that rows once had. Photos on Commons, Wikidata items and older
  documents may still carry them, so a table of former and present ids belongs to the matching, and a new id is never
  one that a monument has had before.
- **To be settled there:** reading Word, Excel and PDF files, scans, a page for a place that has none, complexes
  and their parts, and orders that remove or change monuments.

**What a trial found (26 December 2026).** 29 ministry orders of 2012 to 2026, their lines matched against the lists as they
stood before each order's date. On 7 orders fetched after the matcher was fixed, the 966 lines whose row
already existed:

| Evidence, each added to those above | right row first | among the first five | taken as likely and right | wrong among the likely |
|---|---|---|---|---|
| place, name and how rare its words are | 65.6% | 87.5% | 0% | – |
| street and house | 72.0% | 91.9% | 12.2% | 0 of 118 |
| date and kind | 75.7% | 93.9% | 11.7% | 0 of 113 |
| the old number, without its suffix | 74.7% | 93.8% | 39.5% | 13 of 395 |
| line and row are each other's best | 74.7% | 93.8% | 59.4% | 16 of 591 (2.7%) |

- On 9 other orders 62 of 654 likely matches were wrong (9.5%), 56 of them lines whose monument had no row yet. At
  least 5 of 9 of the wrong ones read by hand were right after all, an id having been used again.
- Of 24 misses read, 15 were look-alikes in one village (two rows both called "Курган"), 3 an ensemble and its part.
- The register adds little as a further vote: 813 instead of 783 likely matches on 1,055 lines, 11 instead of 7 of them wrong.
  Many of its records repeat the orders. As a witness it serves: where its point lay within 100 m of the row found, 450 of
  462 matches were right. Former street names gave no gain here; there were too few buildings to judge.
- 19 of 65 PDFs had little or no text layer. A number was read from 10,928 of the 11,121 lines, by a reader
  adjusted to the first 22 orders.

So its design begins with these: likely matches are preselected and never applied unseen; the others show five
candidates; "no row yet" and "split this group" are answers like any other; look-alikes are shown as a set and
assigned together; line and row must be each other's best; a differing count, part number or old number warns;
the register's point warns and does not vote; the table read from a document is checked before it is matched.

### Addresses on renamed streets

The site lists the rows whose street has only a former name in OpenStreetMap, within the row's settlement, and
proposes the new one in the form the lists already use in 8,167 rows, the new name and the old one in brackets:
`вул. Антоновича (Горького), 3`. A person confirms each, with the council's decision to be looked up where the
map is doubted; several new names for one old, or a name that is both a former and a current one, are shown as a
choice. A street renamed later shows up at the next look. A first try on five towns found 14 of 1,407 rows with a
street to be out of date in this way, and 19 whose street name is both. It comes with stage 3, since it uses
the same places and streets as the matching. A renamed settlement is found by the place code in the same way.

### The state register and the documents

A row's side panel shows its Wikidata item, its register record and its documents, each value beside the row's
own and a button to take it.

- **A match** by a full protection number that is in one row, with a word of the name shared, is offered as
  likely. Everything else is offered as possible, with the reasons. A match counts only once a person confirms
  it. A bare number (`327`) counts only within its region and with the place or the name, and a match without a
  number was wrong in about 5 % of a test, so those are opened row by row.
- **Where confirmed matches are kept:** as the record's address in the site's own data at first **(my call)**. A
  field in the row or a property on Wikidata would be better in the long run and is for the communities.
- **Documents:** the lists in Wikisource are the source, since they can be read through the API. The decisions a
  register record names are matched with them by number, year and issuer, and proposed as the row's reference.
- **The register is copied** to the site's server for matching, under its CC BY 4.0, slowly and with the source named
  in the panel. An export of September 2026 is at hand to begin with. A value taken into
  a list names the register in the edit summary **(my call)**.
- **To Wikidata go single facts that a person has confirmed** **(my call)**: a number, a date, a point, the deciding
  document, each with a reference to the register's record, which also names the source as CC BY asks. This is
  no looser than what was done before: the lists are CC BY-SA and their facts are on Wikidata, which is CC0. Not
  sent are descriptions and other texts, and nothing is imported there in bulk before the ministry has agreed.
  Scans and photos in the records may have other authors, so they are linked and not copied.
- **Each country's register** is a small adapter on the server that gives records in one common form. Only
  Ukraine's is written.

## Wikidata

Compared, and saved when the person chooses: the id (P2186), the image (P18), the Commons category (P373), the
coordinates (P625), the street address (P6375), the place (P131) and the heritage designation (P1435). The editor
shows the row's and the item's value and never decides which is right. A value is added or replaced, with its
qualifiers and references left alone; nothing is deleted. A row without an item can be given one after a search
for an existing one, since duplicates are a known trouble. Statements say in their reference that they come from
the wiki list or the document.

In stage 1 the row's menu and form open a comparison of the id, the image, the category, the coordinates (told apart from 50 m on, with the
distance) and the address; the place and the designation, which are items, come with saving. "Use this value" changes the list alone. When the
item has another monument's id, that is said and none of its values is offered.

The gadget saves there through `mediawiki.ForeignApi`, the site with its token. The list and the item are two
saves, and the result of each is told.

## Order of work

Each stage has a plan and pull requests of its own, and is useful without the next.

1. **The editor as a user script, then a gadget,** with the Ukrainian files and one other country's for proof.
   No server and no consumer needed.
2. **The site:** the same editor, search over all lists, ids and duplicates checked against all of them at once,
   moves between pages.
   It also gives **the contest's list of broken rows**, so that finding them needs nobody to open the page or run the script: the finder reads the
   lists on a schedule and writes one page, by a bot account that the owner chooses and the community allows. What a template can
   notice itself, such as an unknown field, may come sooner by a tracking category.
3. **Add data, reconcile, apply:** the matching, then its sources in turn: orders, the register with its panel,
   renamed streets.
4. **Saving to Wikidata,** in both, in bulk by the same three steps. Showing the differences comes with stage 1, since it only reads.

The first plan is for stage 1 only.

What was decided while building, with what it costs, and the known gaps are in
[the app's DECISIONS.md](../../../apps/monument-lists/DECISIONS.md).

## Success

- An editor who has never seen the row template corrects a number, adds a photo and adds a row unaided.
- Over the lists used for testing, no text sent differs outside the values changed.
- An order of 50 monuments that already have rows is worked through in one sitting, without opening a page's
  wikitext. The regular editors are asked for the time it takes today, for comparison.
- Another country's team gets a working table from its existing configuration.

## Risks and open points

- **The register's licence** is read from the footer of its main site. A short question to the ministry, whether it
  covers the records at the `arches.` address and whether facts may go to Wikidata in bulk under CC0, would settle
  both; neither the lists nor single confirmed facts wait for it.
- **The consumer on Meta** is the owner's to register before stage 2. The popular bot waits for one too; they are
  separate, since the addresses differ.
- **One person makes most edits.** A clickable first version is shown to the regular editors before stage 1's
  screens settle. The owner and the team arrange that, and who puts the script on the wiki.
- **Coordinates in wartime.** The lists have coordinates in every region. The editor proposes none by itself; whether
  some regions need more care is for the editors to say.
- **Large pages** are slow to save, and some come near the wiki's limit for expanded templates. The editor warns
  when a page nears it; splitting pages stays by hand.

## Left to the builder

The layout beyond the sketch, the table's rendering for 592 rows, the storage of the site's copy, the map
component (tiles must come from Wikimedia, as Toolforge's rules on third parties ask), the matching's scores,
and the way the gadget's files are built and handed over.
