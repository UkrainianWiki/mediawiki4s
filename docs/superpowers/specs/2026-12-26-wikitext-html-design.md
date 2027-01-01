# From wikitext to HTML without MediaWiki

Status: approved by the owner, 2026-12-26, with the classic HTML first. The trial (step 0) is done, [its findings](#what-the-trial-found) are below, and the owner decided to go on. Step 1 is [done](../plans/2026-12-26-wikitext-transclusion.md), and so are [step 2](../plans/2026-12-27-wikitext-expansion.md) and [step 3](../plans/2026-12-27-wikitext-lua.md). [Step 4](../plans/2026-12-28-wikitext-html.md) and [step 5](../plans/2026-12-28-wikitext-files-refs.md) are done, [compared with real pages](../../research/2026-12-28-wikitext-html.md).
It builds on stage 1 of [the parser](2026-12-26-wikitext-parser-design.md). What it says of MediaWiki was read in the source of 1.47.

## Why

The editor of monument lists has to show a row as the wiki will show it, right after a change. MediaWiki is slow at that: the longest list, 592 rows, took it
5.5 s, of them 1.4 s in Lua, and 8.5 s with the network, for 1.2 MB of HTML (one run, 2026-12-26). It also starts from the beginning for every change of one row.

The owner asked for a general renderer and not one that knows these lists, since the lists use styles, references and Lua modules through their
templates anyway; and that other tools may use it in place of MediaWiki, through an API like MediaWiki's.

## Goals

- **The same HTML as MediaWiki 1.47** for what is supported: the page's body as its parser makes it. What `action=parse` adds afterwards (links to edit a
  section, the contents box, whole addresses) is a last stage of its own.
- **Nothing is wrong in silence.** What is not supported is named in the result, with its place.
- **Fast after a change:** the longest list whole within 1 s, and within 100 ms after a change of one row, on a warm JVM. These are aims; [the trial](#what-the-trial-found) met the first and nearly the second.
- **Useful in steps.** The expanded text of a page is worth having without HTML: categories that templates add, for example.
- **No network of its own.** Pages, templates and facts of files come from what the caller gives: a dump, a cache, the API or memory.

Not goals: a wiki. It saves nothing, knows no accounts, runs no jobs. Every extension of Wikimedia's wikis is no goal either: formulas and scores stay
named as not supported until somebody needs one, as maps did until [their plan](../plans/2026-12-29-wikitext-maps.md), and coordinates and
page indicators until [theirs](../plans/2026-12-29-wikitext-coordinates-indicators.md). Image maps, timelines and the sizes of pages came with
[a third](../plans/2026-12-30-wikitext-image-maps-timelines-sizes.md); a timeline is shown by the picture that a wiki has drawn, and as Wikimedia's wikis show it, not as 1.47.

## What the lists need

Counted on 2026-12-26 over the 1,669 pages that call `ВЛП-рядок` or `ВЛЗ-рядок`, from the wiki's own records. The functions are those written in templates that
over 1 % of the lists use, so a few are in branches that no list takes.

| | |
| --- | --- |
| Templates | 111 in all, 48 on over 1 % of the pages |
| Lua modules, with their data and styles | 54 in all, 24 on over 1 %. `UkWikiLink` on every page, `String` on all but three, so **not even one row can do without Lua** |
| Wikidata | `#property` stands in one of these templates, `Commonscat-inline`, on 1,291 pages; the trial's four lists did not come to it |
| `Cite web` | on 83 pages; with it come the modules of `Citation/CS1` |
| Functions | `#invoke`, `#tag`, `#switch`, `#if`, `#ifeq`, `#ifexpr`, `#iferror`, `#expr`, `#property`, `ns`, `lc`, `urlencode`, `padleft` |
| Variables | `PAGENAME`, `NAMESPACE`, `FULLPAGENAME`, `FULLPAGENAMEE` |
| `mw` library, without `Citation/CS1` | 20 names in `mw.ustring`, `mw.title`, `mw.text`, `mw.html`, `mw.uri`, `mw.site`, `mw.language`, and `mw.loadData` |
| `mw` library, `Citation/CS1` | 34 names, `mw.wikibase`, `mw.message` and `mw.ext.data` among them |

## Which HTML

MediaWiki has two parsers with two kinds of HTML. The classic one is plain. Parsoid's has marks from which the wikitext can be made again.

What the Ukrainian Wikipedia gave on 2026-12-26 (MediaWiki 1.48.0-wmf.9), for two lists:

- **a page as viewed:** Parsoid's;
- **`action=parse`:** the classic one, and Parsoid's only with `parser=parsoid`.

In MediaWiki 1.47 [Parsoid is the default](https://www.mediawiki.org/wiki/Release_notes/1.47), and Wikimedia aims to have
[all its wikis on it by the end of June 2027](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Updates). No end of the classic one is announced on these pages.

**The classic one comes first**, as the owner decided: it is what `action=parse` gives unless told otherwise, which is the API that other tools use, and it is
smaller. For the editor the two look alike, as the trial showed on one list.

**Parsoid's would not be a small addition later.** It reads the result of each template by itself, as if it stood at the start of a line, while the classic
parser reads the page's text after everything was put in. So the same page can have other elements, not only other marks. Expansion, Lua, references and the source of pages would serve
both; the reading and the building of HTML would be written a second time.

## How it works

A page goes through three phases:

1. **Expand.** The nodes of the page are walked and each call is replaced by its template's text, by the rules of MediaWiki's preprocessor: the page of a template read as
   it is transcluded, parameters with defaults, functions, variables, `#invoke`. Arguments are expanded only when they are used.
2. **Read** the expanded text as the classic parser does, in its order: tags of HTML, tables, rules, switches, headings, links, bold and italic, links to
   the web, then lists and paragraphs.
3. **Finish:** the texts that were set aside come back, badly nested tags are repaired, styles that come twice are dropped.

**Expansion gives more than a text.** MediaWiki runs a tag such as `<ref>` during phase 1 and leaves a mark in the text for what it gives. A reference is numbered
at that moment, even if its mark never reaches the page, and once if its mark comes twice. So the result of phase 1 is:

- the text, with marks;
- the tags that were run, in their order, with what each needs;
- what the page as a whole gets: categories, sort key, title to show, warnings;
- the place in the source from which each piece came, so that a problem has a place and the editor finds its row in the HTML.

There are two forms of it, as in MediaWiki: `expandtemplates` writes tags back as they were, and rendering runs them. Both are there from the start.

**A reader of its own.** Expanded text is not a page to parse again: braces that came together by chance are no call any more, and one template opens a table that others fill and a
third closes. The parser's stages 2 and 3 are for reading and changing the source of a page, and keep each element inside its node. So phase 2 is written
here, as MediaWiki's passes, and shares only small parts with them (attributes, addresses, titles). The parser's stages are then not needed for HTML, nor the other way round.

**A change of one row.** The result of each outermost call is kept, whole as listed above. It is used again when all is the same that it depended on:

- the call's own text and the page's name;
- every page that it read or looked for in vain, with its revision, redirects among them; the page's own text, if a module read that;
- the facts of files and other pages that it asked for.

A result that read the time is not kept. The tags of all calls are then run again in the page's order, which numbers the references anew, and the shares of the page's limits are added up again; a page that
gets over a limit is expanded anew without anything kept. Phases 2 and 3 are done for the whole page. MediaWiki keeps no expansion that holds a reference; we can, because the
tags are kept as a list and not as finished text.

**What the caller gives.** One port, `PageSource`, with four kinds of questions, each for one or for many at once, since Lua asks one at a time:

- the wikitext of a page and its revision;
- whether a page exists, and where a redirect leads;
- a file's size, and its address at a width;
- the wiki's own words: interface messages in its language, namespaces, prefixes of other wikis.

Wikidata's step needs a fifth: which item a page has, and the item's statements and labels with its revision. They are no page's wikitext, so that step's plan adds the question.

"I do not know" is an answer of its own and becomes a problem; it never reads as "there is no such page". The time is given too, so the same input gives the same HTML.
Sources are a map in memory, `mediawiki4s-dumps-pages`, and the API over `mediawiki4s-cache`. Templates are few and shared by all lists, so after the first page little is asked.

**The result** has the HTML, the problems with their places, and what was used: templates, modules, files, categories, links.

**What is not supported** cannot stay where it stands: in `{{#if:{{#property:P1}}|A|B}}` its text would choose A. So whatever reads such a value, a function, a condition or a
module, is not supported either, up to the outermost call. That call is shown as its wikitext, marked, and is in the problems. The rest of the page is rendered.

## Lua

`#invoke` runs Lua 5.1 with Scribunto's library `mw`. Its Lua half (`mw.lua`, `mw.html.lua`, `mw.text.lua` and 12 more files) can be used as it is, fetched at
a pinned commit: its licence, GPL 2 or later with parts under MIT, goes with ours, GPL 3 or later. Its PHP half, the functions that these files call, is
written again in Scala.

**Lua itself is our own: Lua 5.1 in Scala** (the owner, 2026-12-27). Step 0 had chosen Cobalt, by four lists. Before step 3 it was compared with the Lua inside MediaWiki 1.47
(PHP's LuaSandbox), and a throw-away Lua of about 620 dense lines was written and timed beside it:

| | Cobalt 0.9.10 | Our own, thrown away | C Lua 5.1 through JNI (luajava 4.2.0) |
| --- | --- | --- | --- |
| The order of `pairs`, and `#`, on 3,000 random tables | 2,664 differ | none differs | not run |
| `1/3` as text (MediaWiki: `0.33333333333333`) | `0.33333333333333331` | the same | not run |
| Endless programs that hide behind `pcall` | go on | stopped | not run |
| A limit of memory | none of its own | not tried | not tried |
| The longest list, warm | 527 ms | 174 ms | 1,165 ms, with Scribunto's own copying of the globals in Lua; ours needs 881 ms with that |
| What a caller needs | 22,700 lines of Java kept by us, since it is not on Maven Central | nothing | a library for each system; a fault in it ends the whole program |

Each gave exactly the wiki's text of every list that it ran. Measured on JDK 21.0.13 with other work on the computer, Cobalt and ours side by side.
GraalVM's compiler (CE 21.0.2) made ours no faster (173 ms). The order matters: of the 1,964 Lua modules of the Ukrainian Wikipedia (2026-12-01) 436 name `pairs`. LuaJ was left out
in step 0.

MediaWiki's own Lua stays the judge: the tests ask it, in the throw-away container.

**Modules are other people's programs.** They get no files, no network, no system functions and no Java classes. Each `#invoke`
starts with fresh globals and the same random numbers, as in Scribunto. A page has a limit of work and of memory for its modules, about 10 s and 50 MB unless the caller says
otherwise (Scribunto's own are 7 s and 50 MB; [Wikimedia sets](https://github.com/wikimedia/operations-mediawiki-config/blob/master/wmf-config/CommonSettings.php) 10 s). Work is
counted instead of time, so that a slow computer gives the same page. MediaWiki's other limits hold too: the depth, the size of the expanded text, the number of
nodes and of expensive functions. A page over a limit gets a problem, never an endless run or a full memory.

## What the trial found

Run on 2026-12-26 on four real lists of 43 to 592 rows from the Ukrainian Wikipedia (MediaWiki 1.48.0-wmf.9), with throwaway code over stage 1 of the
parser, Scribunto's Lua files of REL1_47 and Cobalt 0.9.10.

**The result can be the same.**

- The expanded text of all four lists is exactly the wiki's `expandtemplates`, up to 579,533 characters.
- The HTML, compared as trees written one element or text to a line, differs from `action=parse` in 20 to 43 lines a list; the longest has over 20,000. All causes are known: marks of the extension
  DiscussionTools; classes that extensions or the wiki's settings add; the arrow of a reference used once; `«` and `»` beside a link, which Ukrainian takes into it; the line break before a category, which goes with it; a class of a picture on its
  frame; one file used by its old name, whose redirect the trial did not follow; the class of a link to a disambiguation page. None needs another way of working.
- Not tested: sizes and addresses of files, missing pages and redirects were taken from the wiki's own HTML, template styles were left out, and no list with `Cite web` was among the four.
- `#property` was not reached in the four lists.

**Times**, median in ms, one thread, on a computer shared with other work (load about 5 on 12 cores), so rough:

| Rows | First page of a new JVM | Whole page, warm | Expansion, HTML | One row changed, warm | Expansion, HTML |
| --- | --- | --- | --- | --- | --- |
| 592 | 1,675 | 544 | 440, 108 | 120 | 15, 104 |
| 163 | 1,112 | 193 | 145, 47 | 54 | 11, 43 |
| 43 | 736 | 81 | 57, 24 | 31 | 9, 22 |

So the aim of 1 s for the whole longest list is met. The aim of 100 ms after a change is **missed by a little** on that list (95 of 100 changes within 133 to 139 ms).
A second run the same evening gave 577 and 127 ms for the longest list, 254 and 102 ms for that of 163 rows, and 188 and 56 ms for the smallest: the other work on the computer shows, most on the short lists.
What is left there is phase 2 over the whole page, written without any care for speed.

**Lua: Cobalt,** which [our own](#lua) has replaced since.

- Most of the time goes into Scribunto's fresh copy of the globals for each `#invoke`, over 3,500 times on the longest list. With Scribunto's own copying in Lua a warm expansion took about 5 s on Cobalt and 2.1 s
  on LuaJ; with the copy made in Scala 0.47 s on Cobalt, the globals still fresh each time. Without any copy it would be 0.17 s, but one call could then change the next.
- LuaJ 3.0.1 lacks `setfenv`, which Scribunto needs. LuaJ 2.0.3 has it, but refuses `unpack(t, nil, nil)`, lacks `string.gfind`, which `Navbox` uses, and fails when a key is removed during `next`, which Lua allows.
- Cobalt had no fault on these pages; it needed only a table `os` from us. It still has to go into our jar, since it is not on Maven Central. Lua's own tests, memory, and how a module that never ends is stopped were **not** tried; they
  belong to step 3.

**The two kinds of HTML look the same.** Chrome's pictures of the smallest list, with the wiki's styles, differ between the classic and Parsoid's HTML in 1,407 of 15.6 million pixels, all in the last part of the page. So an editor
can show the classic one. Ours differs there only by the links to edit a section and one empty paragraph (the category's line break above).

## Approaches

| | For | Against |
| --- | --- | --- |
| **A general renderer of our own** (the owner's choice) | works without a network, keeps what did not change, serves other tools | the largest part of the project so far |
| Only what the lists need, by hand | quick to have | wrong as soon as a template changes; no use to anybody else |
| MediaWiki in a container beside the editor | exact | Docker for every user; as slow as the wiki |
| The wiki's API, one row at a time | exact, exists today: one row took 0.05 s in MediaWiki | needs the network for each change; a row alone lacks its table and the references of the page |

The last one is a good stopgap: the editor can begin with it and does not have to wait for this.

## Steps

Each has a plan of its own and lands as its own pull requests.

| | What | What it gives |
| --- | --- | --- |
| 0 | **A trial, thrown away:** one row and one long list through every stage, on both Lua libraries | whether the times above can be had, which Lua, and how far the two kinds of HTML differ to the eye. The owner decides on it whether to go on |
| 1 | **The parser reads a page as it is transcluded**, and knows which functions need their `#` | what expansion cannot do without |
| 2 | **Expansion** (`mediawiki4s-wikitext-expand`): templates, the functions above, variables | the text of pages without Lua, as `expandtemplates` gives it, and the categories that templates add |
| 3 | **Lua** (`mediawiki4s-wikitext-lua`): the library without what only `Citation/CS1` needs | the rows of the lists as expanded text, but for those with `Cite web` or Wikidata |
| 4 | **HTML** (`mediawiki4s-wikitext-html`): the reader, the finish, links | a row as a table |
| 5 | **References, files, styles**, one pull request each | the lists but for `Cite web` and Wikidata; the editor can move to it |
| 6 | **`Cite web` and Wikidata**: `Citation/CS1`, `#property`, `mw.wikibase` | all lists |
| 7 | **The API**, below | other tools |

The parser's stages 2 and 3 stay useful for bots that read and change pages, and can come before, after or beside these.

**Styles** are CSS that anybody may write on a wiki, so `<templatestyles>` needs a filter of CSS as strict as MediaWiki's (`wikimedia/css-sanitizer`), with its tests. Until it is there styles are
left out and named as a problem; they are never passed through.

## An API like MediaWiki's

A small server that answers `action=parse` and `action=expandtemplates` in MediaWiki's own JSON, `formatversion=1` and `2`, by GET and POST, so that a tool needs only another address.

- It only reads. Any other action is refused in MediaWiki's form of an error, with a code.
- A parameter that it knows and does not support is refused too, never left out in silence. A parameter that MediaWiki does not know gets its warning, as there.
- What was not rendered comes as warnings in the answer.
- It listens on this computer alone unless told otherwise, and limits how many pages are rendered at once.
- Its answers are checked with our own bindings `Parse` and `ExpandTemplates`, and against a MediaWiki in the container.

Parsoid's address for this (`/transform/wikitext/to/html`) belongs to Parsoid's HTML and waits for it.

## Tests

- **MediaWiki's `parserTests`** at the tag of 1.47: 30 files; the main one alone has 645 tests, 599 of them with an expected result for the classic parser. Every test runs. One
  that fails stands in a table with its reason, or with the step that it waits for; an entry no longer needed fails the build. They are downloaded at a pinned
  commit and kept in the cache, never copied, as the parser's other suites are. Parsoid's results in the same files wait for Parsoid's HTML.
- **Scribunto's own tests** of its library, in the same way, for step 3.
- **The lists.** `expandtemplates` (step 3) and `parse` (from step 4) of all 1,650 lists in the project's namespace, compared by hand with a script. The
  templates are read before and after, and a page whose templates changed in between is asked again. Texts are compared as they are, HTML as trees, without the
  order of attributes and the report of limits. Every difference is explained or fixed. The wiki runs a newer MediaWiki than 1.47; where the two differ 1.47 is right for us, and the difference is noted.
- **Other pages,** so that it stays general: some thousands of the Ukrainian Wikipedia's articles at random, with the share that is the same and the reasons for the others, in a note.
- **A change** gives the same HTML as rendering the page anew, for thousands of random changes of rows.
- **Hostile pages:** templates that call themselves, texts that grow at every level, modules that never end or fill the memory.
- **In the repository** only made-up pages, since real ones name accounts.

## Constraints

- Published modules, under the compatibility policy after the first release. Each module depends only on those before it, so that who wants the parser alone gets no Lua.
- The code style rules, `compatCheck` and the smoke test, as for any published module. Decisions and gaps go in one list in each module, as in `wikitext/DECISIONS.md`.
- The page of a caller is shown in a browser, so the HTML goes through the same filter of tags and attributes as MediaWiki's. The cases of `sanitizer.txt` in `parserTests` are all required.

## Risks

- **Size.** The renderer is much larger than stage 1 of the parser. Step 0 shows early whether the way is right, for little work.
- **MediaWiki changes.** We follow 1.47, and the wikis are already at 1.48. The comparison with the lists shows when it matters.
- **Templates change every day.** A new function in a template is a problem in the result, not a wrong page.
- **Patterns on Unicode.** `mw.ustring` is used on every list and is slow when it is written in Lua. Its functions are written in Scala.

## Left to the builder

The names, the split into files, how kept results are found and dropped, and the form of `problems`.

## Decided and open

- The classic HTML comes first, and a trial before everything else (the owner, 2026-12-26).
- Lua 5.1 of our own in Scala, in the place of Cobalt (the owner, 2026-12-27).
- **Which tools is the API for?** The monument lists editor first, then mwoffliner, once Wikidata is there; MediaWiki's own tests are a goal too (the owner, 2026-12-29). [Who asks what](../../research/2026-12-29-wikitext-api-clients.md).
