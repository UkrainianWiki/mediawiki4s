# From wikitext to HTML without MediaWiki

Status: a draft for the owner, 2026-12-26. The owner asked for this design that day; building it needs their approval of it.
It continues [the parser's design](2026-12-26-wikitext-parser-design.md), whose stages 2 and 3 it needs.

## Why

The editor of monument lists has to show a row as the wiki will show it, right after a change. MediaWiki is slow at that: the longest list, 592 rows, took it
5.5 s, of them 1.4 s in Lua, and 8.5 s with the network, for 1.2 MB of HTML (one run, 2026-12-26). It also starts from the beginning for every change of one row.

The owner asked for a general renderer and not one that knows these lists, since the lists use styles, references and Lua modules through their
templates anyway; and that other tools may use it in place of MediaWiki, through an API like MediaWiki's.

## Goals

- **The same HTML as MediaWiki 1.47** for what is supported, judged by MediaWiki.
- **Nothing is wrong in silence.** What is not supported is named in the result, with its place.
- **Fast after a change:** the longest list whole within 1 s, and within 100 ms after a change of one row, on a warm JVM. These are aims, not measurements.
- **Useful in steps.** The expanded text of a page is worth having without HTML: categories that templates add, for example.
- **No network of its own.** Pages, templates and facts of files come from what the caller gives: a dump, a cache, the API or memory.

Not goals: a wiki. It saves nothing, knows no accounts, runs no jobs. Every extension of Wikimedia's wikis is no goal either: maps, formulas and scores stay
named as not supported until somebody needs one.

## What the lists need

Counted on 2026-12-26 over the 1,669 pages that call `ВЛП-рядок` or `ВЛЗ-рядок`, from the wiki's own records. The functions are those written in templates that
over 1 % of the lists use, so a few are in branches that no list takes.

| | |
| --- | --- |
| Templates | 111 in all, 48 on over 1 % of the pages |
| Lua modules, with their data and styles | 54 in all, 24 on over 1 %. `UkWikiLink` on every page, `String` on all but three, so **not even one row can do without Lua** |
| `Cite web` | on 83 pages; with it come the modules of `Citation/CS1` |
| Functions | `#invoke`, `#tag`, `#switch`, `#if`, `#ifeq`, `#ifexpr`, `#iferror`, `#expr`, `#property` (Wikidata), `ns`, `lc`, `urlencode`, `padleft` |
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
smaller. For the editor the two should look alike, since the same styles apply; step 5 checks that on some lists. Parsoid's may follow. So the
page is built as a tree of HTML elements that knows from which node of the source each came, and writing it out is a last step of its own. Parsoid's marks
(`data-mw`, `about`, sections) can be made from that; whether its exact text can, is not known before somebody tries.

## How it works

1. **Expand.** The parser's nodes are walked, and each call is replaced by its template's text with the arguments put in, by the rules of MediaWiki's
   preprocessor: `<includeonly>`, `<noinclude>` and `<onlyinclude>` of a page that is transcluded, parameters with defaults, functions, variables, `#invoke`.
   Arguments are expanded only when they are used. What a tag holds is set aside, as MediaWiki does, and comes back at the end.
2. **Read.** The parser's stages 2 and 3 read the expanded text: links, tags, bold and italic, tables, lists, paragraphs.
3. **Build** the tree of HTML: sections and their ids, links to pages that do not exist, files, references and their list, the styles of `<templatestyles>`,
   and the repair of badly nested tags as MediaWiki's last step does it.
4. **Write** the tree as text.

**A change of one row.** Most of the time goes into step 1, so only its results are kept: the expanded text of each outermost call, under the call's text and everything
that its expansion read (templates with their revisions, the page's name, the facts of files). After a change the calls with the same text are not expanded
again. Steps 2 to 4 are done for the whole page, because an unclosed tag or table of one row changes the next ones, and because references are numbered
through the page. Reading is cheap: 5,000 pages took the parser under 0.8 s with links (stage 1). A call that read the time, a random number or something that
only the page as a whole knows is not kept.

**What the caller gives:**

```scala
trait PageSource:
  def text(title: PageTitle): Option[SourceText]        // the wikitext and its revision
  def facts(titles: Set[PageTitle]): Map[PageTitle, PageFacts]  // exists, redirect, size and address of a file

val rendered = Renderer(syntax, site, source).render(title, text, now)
rendered.html        // the page
rendered.problems    // what is not supported or failed, with its place
rendered.used        // templates, modules, files, categories
```

`now` is a parameter, so the same input gives the same HTML. The sources are small: a map in memory; `mediawiki4s-dumps-pages`; the API over
`mediawiki4s-cache`. Templates are few and shared by all lists, so after the first page nothing is asked.

**What is not supported** stands in the page as its own wikitext, is marked, and is in `problems`. The page's other parts are rendered.

## Lua

`#invoke` runs Lua 5.1 with Scribunto's library `mw`. Its Lua half (`mw.lua`, `mw.html.lua`, `mw.text.lua` and 12 more files) can be used as it is, fetched at
a pinned commit: its licence, GPL 2 or later with parts under MIT, goes with ours, GPL 3 or later. Its PHP half, the functions that these files call, is
written again in Scala.

| Lua on the JVM | For | Against |
| --- | --- | --- |
| [Cobalt](https://codeberg.org/cc-tweaked/Cobalt) 0.9.10 (November 2026) | active; can stop a running program at any point; MIT | Lua 5.2 with parts of later ones, so differences from 5.1 have to be looked for; "no guarantee of API stability"; only in its authors' Maven repository, not on Maven Central, so our published module cannot simply depend on it |
| [LuaJ](https://central.sonatype.com/artifact/org.luaj/luaj-jse) 3.0.1 (2015) | on Maven Central; ran Scribunto's modules in the offline reader XOWA | no release for 11 years |
| Lua itself, as a program beside the JVM | what MediaWiki does | a program for each system; not one jar |

**A trial decides** between the first two before the step is planned: the modules of the lists and Lua's own tests on both, with time, memory and how a module that never
ends is stopped. Cobalt would be put into our jar under a package of ours, which its licence allows. The rest of the code sees Lua only through a port of
our own, so the choice can be changed.

**Modules are other people's programs.** They get no files, no network, no system functions and no Java classes. Each page has a limit of time and
of memory for its modules, 10 s and 50 MB unless the caller says otherwise, and each `#invoke` starts with fresh globals, as in Scribunto. Templates have MediaWiki's limits too: the depth, the size of the
expanded text and the number of nodes. A page over a limit gets a problem, never an endless run or a full memory.

## Approaches

| | For | Against |
| --- | --- | --- |
| **A general renderer of our own** (the owner's choice) | works without a network, keeps what did not change, serves other tools | the largest part of the project so far |
| Only what the lists need, by hand | quick to have | wrong as soon as a template changes; no use to anybody else |
| MediaWiki in a container beside the editor | exact | Docker for every user; as slow as the wiki |
| The wiki's API, one row at a time | exact, exists today: one row took 0.05 s in MediaWiki | needs the network for each change; a row alone lacks its table and the references of the page |

The last one is a good stopgap: the editor can begin with it and does not have to wait for this.

## Steps

Each is useful alone, has a plan of its own and lands as its own pull requests.

| | What | What it gives |
| --- | --- | --- |
| 1 | **Expansion** (`mediawiki4s-wikitext-expand`): templates, the functions above, variables | the text of a page as `expandtemplates` gives it; the categories that templates add |
| 2 | **Lua** (`mediawiki4s-wikitext-lua`): the trial, the library without `Citation/CS1` | every row of the lists as expanded text |
| 3 | **The parser's stage 2**, links to the web, tags, bold and italic, as designed | |
| 4 | **The parser's stage 3**, tables and lists, as designed | |
| 5 | **HTML** (`mediawiki4s-wikitext-html`): the classic one, references, styles, files | the lists but for those with `Cite web` or Wikidata; the editor can move to it |
| 6 | **`Cite web` and Wikidata**: `Citation/CS1`, `#property`, `mw.wikibase` | all lists |
| 7 | **The API**, below | other tools |

Steps 3 and 4 depend on nothing here and may come first. Parsoid's HTML would be a step after 7 with a design of its own.

## An API like MediaWiki's

A small server that answers `action=parse` and `action=expandtemplates` in MediaWiki's own JSON, `formatversion=1` and `2`, by GET and POST, so that a tool needs only another address.

- It only reads. Any other action is refused in MediaWiki's form of an error, with a code.
- A parameter that it knows and does not support is refused too, never left out in silence. A parameter that MediaWiki does not know gets its warning, as there.
- What was not rendered comes as warnings in the answer.
- It listens on this computer alone unless told otherwise, and limits how many pages are rendered at once.
- Its answers are checked with our own bindings `Parse` and `ExpandTemplates`, and against a MediaWiki in the container.

Parsoid's own address for this (`/transform/wikitext/to/html`) belongs to Parsoid's HTML and waits for it.

## Tests

- **MediaWiki's `parserTests`** at the tag of 1.47: 30 files; the main one alone has 645 tests, 599 of them with an expected result for the classic parser. Every test runs. One
  that fails stands in a table with its reason, or with the step that it waits for; an entry no longer needed fails the build. They are downloaded at a pinned
  commit and kept in the cache, never copied, as the parser's other suites are. Parsoid's results in the same files wait for Parsoid's HTML.
- **Scribunto's own tests** of its library, in the same way, for step 2.
- **The lists.** `expandtemplates` (steps 1 and 2) and `parse` (steps 5 and 6) of all 1,650 lists in the project's namespace, compared by hand with a script. The
  templates are read before and after, and a page whose templates changed in between is asked again. Texts are compared as they are, HTML as trees, without the
  order of attributes and the report of limits. Every difference is explained or fixed.
- **Other pages,** so that it stays general: some thousands of the Ukrainian Wikipedia's articles at random, with the share that is the same and the reasons for the others, in a note.
- **A change** gives the same HTML as rendering the page anew, for thousands of random changes of rows.
- **Hostile pages:** templates that call themselves, texts that grow at every level, modules that never end or fill the memory.
- **In the repository** only made-up pages, since real ones name accounts.

## Constraints

- Published modules, under the compatibility policy after the first release. Each module depends only on those before it, so that who wants the parser alone gets no Lua.
- The code style rules, `compatCheck` and the smoke test, as for any published module. Decisions and gaps go in one list in each module, as in `wikitext/DECISIONS.md`.
- The page of a caller is shown in a browser, so the HTML goes through the same filter of tags and attributes as MediaWiki's. The cases of `sanitizer.txt` in `parserTests` are all required.

## Risks

- **Size.** The renderer is much larger than stage 1 of the parser. Steps 1 and 2 show early how far the lists' templates are from MediaWiki.
- **MediaWiki changes.** We follow 1.47, and the wikis are already at 1.48. The comparison with the lists shows when it matters.
- **Templates change every day.** A new function in a template is a problem in the result, not a wrong page.
- **Patterns on Unicode.** `mw.ustring` is used on every list and is slow when it is written in Lua. Its functions are written in Scala.

## Left to the builder

The names, the split into files, how kept results are found and dropped, and the form of `problems`.

## For the owner

1. Is the classic HTML first still right, now that readers of the Ukrainian Wikipedia see Parsoid's? This design says yes.
2. Which comes first, the steps for the editor (1, 2, then 3 to 5) or the parser's stages 2 and 3? This design says 1 and 2.
3. Which tools is the API for? It decides which parameters of `action=parse` come first.
