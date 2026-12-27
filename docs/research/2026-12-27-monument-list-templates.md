# The templates of the Ukrainian monument lists: what a row costs, and what could be changed

2026-12-27. **State: postponed by the owner.** Nothing here has been changed on the wiki, and nothing is to be published before the open points below are looked at.

The lists of Wiki Loves Monuments (row template [`ВЛП-рядок`](https://uk.wikipedia.org/wiki/Шаблон:ВЛП-рядок), on 1,560 project pages) and of Wiki Loves Earth
([`ВЛЗ-рядок`](https://uk.wikipedia.org/wiki/Шаблон:ВЛЗ-рядок), on 90) were measured on uk.wikipedia (MediaWiki 1.48 wmf) by anonymous reads. Altered templates were tried through
the TemplateSandbox parameters of `action=parse`; nothing was saved. The row texts are of 2026-12-26.

## Rows are missing today

13 lists (11 of monuments, 2 of nature) are at MediaWiki's limit of 2,097,152 bytes of expanded text. About 230 rows are not drawn for readers, 85 of 549 on the
worst list. The longest nature list is at 99.7 % of the limit. So the size of the expanded text matters more than the time.

## What a row costs

| | `ВЛП-рядок` | `ВЛЗ-рядок` |
| --- | --- | --- |
| Nodes | about 230 | about 130 |
| Expanded text | 2.8 kB | 5 kB |
| HTML | 2 kB | 3.6 kB |
| `#invoke` | 6: `UkWikiLink` 3, `String` 2 for the colour and 1 for the ID | 3: `UkWikiLink` 2, `Якір` 1 |

- The description in the upload link is percent-encoded, 6 bytes a Cyrillic letter, and MediaWiki counts a text again at each level of templates, here about four times.
- An external link that begins with `//` is in the HTML twice (`data-mw-original-href`), one with `https://` once.
- Pictures are about half of the processor time (320 mixed rows: median 3.40 s, without them 1.66 s, 7 rounds). Templates cannot change that.
- What stands around the rows is cheap, but for `Mapframe маркери` on 23 nature lists (0.38 s of Lua on the longest).

## The variants, on the longest lists

Processor and Lua time in seconds, the least and the median of 5 rounds. The servers differ 2 to 2.5 times for one text, so the counts say more.

| Monuments, 592 rows | Nodes | Expanded | HTML | Processor | Lua |
| --- | --- | --- | --- | --- | --- |
| Now | 147,107 | 1.70 MB | 1.229 MB | 2.83, 5.38 | 0.68, 1.34 |
| `7-same` | 109,925 | 1.61 | 1.229 | 2.09, 3.55 | 0.34, 0.57 |
| `8-all` | 106,373 | 1.61 | 1.160 | 2.03, 3.57 | 0.17, 0.30 |
| `9-short` | about 106,000 (estimate) | 1.24 | 1.057 | not measured | |
| One Lua call a row, straight from the page | 30,810 | 0.78 | 1.160 | 1.56, 2.73 | 0.20, 0.36 |
| The same inside the template, short addresses | at most 48,506 | 1.15 | 1.057 | not measured | |

| Nature, 403 rows | Nodes | Expanded | HTML |
| --- | --- | --- | --- |
| Now | 60,106 | 2.09 MB | 1.478 MB |
| `7-same` | 42,855 | 1.72 | 1.478 |
| `8-all` | 40,034 | 1.68 | 1.289 |
| `9-short` | not measured | 1.15 | 1.136 |

## What is suggested

In this order; each contains the one before, but for the last. No parameter of a row changes in any.

1. **`7-same`, the row templates only.** The colour by the first two characters of the type; the ID looked at without Lua; `UkWikiLink` called directly; `Множина` and the
   coordinates written out in the row. The HTML is the same but for random ids of citations. Both cut nature lists are whole again, the two longest cut monument lists are not. Low risk.
2. **`8-all`.** `https://` in the links, one call of `UkWikiLink` a row, no `{{anchor}}` in nature rows. It needs the corrected module (below). The HTML differs in the doubled
   attribute, an empty anchor whose id the row has anyway, and the links that were read wrongly. `https://` alone takes 69 kB from the HTML and is the simplest edit of all.
3. **`9-short`, recommended.** The module writes the description of the upload link in one call and leaves Cyrillic letters as they are. Expanded text −27 % for monuments and −45 % for
   nature, HTML −14 % and −23 %. All rows are back on the four cut lists tried (549, 469, 371 and 370 rows). The addresses are the same once decoded; the page name in the
   map link of a nature row becomes a constant, as it is for monuments. Low to medium risk: `UkWikiLink` gets a function.
4. **The whole row in one Lua module** instead: nodes −67 % or more, the size hardly below 3. About 120 lines of Lua that volunteers would have to keep, and the trial leaves out tracking
   categories and coordinates that are not numbers. Not recommended unless our own renderer needs it.

**A fault of today, to be mended in any case:** [`Модуль:UkWikiLink`](https://uk.wikipedia.org/wiki/Модуль:UkWikiLink) misreads a value in which a plain `[[A]]` stands before `[[B|C]]`.
437 of 116,245 monument rows have a wrong upload description by it.

**Not worth it:** the colours of rows in TemplateStyles (about 36 bytes a row); leaving out the hidden coordinates (HTML −2 %, and sorting or maps may use them); `Navbox`, header and footer; one
call of Lua for a whole list, which would change the text that bots read.

**Not to be touched for the lists' sake:** `Модуль:String`, `Множина`, `Yesno` and `Якір`, each on over 6,000 pages, mostly articles. `UkWikiLink` is on 2,757 pages, nearly all of projects; the 20
looked at of the 1,082 without either row template use `WLM-рядок`, which has the same links and calls and for which no variant was tried.

## How sameness was checked

320 monument and 300 nature rows, half at random and the rest chosen for rare parameters, by their HTML. Over all 116,245 monument rows, offline, the new rule for the colour differs
in one row and the one for the ID in none.

## Open, before anything is published

- `9-short` on the other nine cut lists. `8-all` brings back every row there, though on one a call was still left out.
- Whether a click on a shortened link fills the upload form of Commons as before: only the addresses were compared.
- Which bots and tools read the rows, and Parsoid's HTML.
- The processor time of `9-short`: TemplateSandbox takes one altered page at a time, so it ran in a trial module with a cost of its own.
- The files of the variants leave out the `<noinclude>` part with the documentation, which has to stay.
- A person publishes it, with an explanation on the talk page; no agent edits the wiki.

## Where it is

The scripts, the altered templates (`variants/`: `wlm-*.wikitext`, `wle-*.wikitext`, `UkWikiLink.lua`, `row.lua`) and a README are in `perf/2026-12-27-list-templates-faster/` of the cache folder
(`$XDG_CACHE_HOME/mediawiki4s`, else `~/.cache/mediawiki4s`). Its `raw/` has texts of pages, which are not to be copied here.
