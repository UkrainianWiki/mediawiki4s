# A wikitext parser of our own: `mediawiki4s-wikitext`

Status: approved by the owner, 2026-12-26. The owner reversed decision 19 of the
[architecture design](2026-11-30-api-client-architecture-design.md) that day, and asked that the parser be checked on the Ukrainian monument
lists and at least pass the tests of mwparserfromhell and Sweble. What was measured is in
[the research note](../../research/2026-12-26-wikitext-parsers.md).

## Why

Bots read and change templates in page texts. Sweble does it well but is hard to read and to change: a generated parser, some Java libraries,
its last original release in 2018. A prototype of 239 lines agreed with MediaWiki on every one of 10,000 pages and 1,650 monument lists,
several times faster than Sweble's preprocessor.

## Goals

- **As MediaWiki reads it.** Where parsers disagree, MediaWiki decides.
- **The source is never lost.** Every node is a span of the text. Saving a page changes only the characters that were meant.
- **Readable.** Each kind of markup in a file of its own, no generated code, no parser library.
- **At least as good as the others** on their own tests, in the sense of "Tests" below.
- **It never fails and never hangs.** Every text is valid wikitext.

Not goals: expanding templates, HTML, and repairing badly nested HTML as a browser does. A wiki does those (`parse`, `expandtemplates`).

## What it looks like

```scala
val page = Wikitext.parse(text, syntax)
val rows = page.templates("ВЛП-рядок")

rows.head.value("фото")                        // Option[String]
page.edited(rows.filter(_.value("фото").isEmpty).map(_.set("фото", "Example.jpg")))
```

- `Wikitext.parse` gives a `Document`: the source and its nodes. It takes a `WikiSyntax`.
- `WikiSyntax` is what a wiki decides: extension tags, the words of its parser functions and variables, URL protocols, and names through
  `TitleCodec`. Which tags hold wikitext (`<ref>`, `<references>`, `<poem>`, `<indicator>`, `<section>` and its German name `<abschnitt>`) no wiki tells, so that is a list
  kept by hand; the content of any other tag, `<gallery>` included, is given as text.
  `WikiSyntax.of(…)` builds it from the wiki's site info; `WikiSyntax.wikimedia(codec)` has the tags of Wikimedia's wikis for use offline.
- `Node` is a sealed type with a case for each kind. `Document.all` walks every node at any depth, in the order of the text.
- A page is read as it is viewed: what is in `<noinclude>` is read, an `<includeonly>` is one node with its text, and the marks of
  `<onlyinclude>` hide nothing. So a call inside `<includeonly>` is not found. A template's page as it is transcluded is read by `Wikitext.parseTranscluded` ([its plan](../plans/2026-12-26-wikitext-transclusion.md)).
- Nothing inside a comment, `<nowiki>` or `<pre>` is a node of the page.
- `Document.categories` gives the categories that the page's own text puts it in, each with its sort key. Those that a template adds are
  not in the text and not here. `[[Category:A|]]` is no link for MediaWiki, so it is not here either.

**Templates**

- `templates(name)` compares names as the wiki does: with or without `Template:` or the wiki's own word, `_` as a space, the first letter by
  the wiki's rule, comments dropped. It finds calls at any depth, in `<ref>` too.
- `value(name)`: the last one counts when a name is given twice. A parameter without a name is numbered among those without one. Blanks
  of a named one are cut as PHP's `trim` cuts them, so a no-break space stays; those of one without a name are kept, as MediaWiki does.
  Comments are dropped. `None` when the call lacks the parameter; an empty
  value is `Some("")`.
- A call whose name no page can have (`{{foo[bar}}`) is still a `Template`, since the preprocessor reads it so, but `isCallable` is `false`
  and `templates(name)` leaves it out. The wiki shows it as text.
- `{{#if:…}}` and `{{PAGENAME}}` are `Template`s too, since only the wiki's words tell them apart: `isFunction` is `true`, and
  `templates(name)` leaves them out.

**Changing a page**

- `set(name, value)` gives an `Edit`: one or more spans with their new texts. It changes the last parameter of that name and keeps the blanks around the
  value; those of a value without a name are part of it. A missing parameter is added at the end, laid out as the last one is.
- An `Edit` is for the document whose call made it. `edited` of any other refuses it with an `IllegalArgumentException`, of one parsed from the same text
  too, since the spans of one text mean nothing in another. Only `set` and `remove` make an `Edit`. It knows its document by a mark and does not
  keep it.
- A value that would break the call (a `|` or `}}` outside links and templates) is refused with an `IllegalArgumentException`; so are two
  edits that overlap. A value with `=` for a parameter without a name is written with its number, and the ones without a name after it get
  theirs too, or they would count from 1 again.
- `remove(name)` takes away every argument of that name, since an earlier one would count again, each from its `|` to the next one, with
  the comments in it. Those without a name after it are written with their numbers. It is refused where `set` would be.
- A page may be broken before it is changed. In `{{Row|a=<ref name="x">|b=1}}⏎{{Row|a=2}}…</ref>|c=3}}` the reference lacks its slash, so for MediaWiki
  and for us the next rows are part of the value of `a`, and a new value would take them away without a word. So `set` and `remove` are refused when
  what they take away holds another call of the same template: in the value at any depth, in the content of any tag in it, or among the attributes of an
  opening tag that lacks its `>`. One that only begins in the tag counts too, as the very next row does when it has the `</ref>`: its `{{` and name are
  text there; and so does one in an opening tag whose closing one is missing, which is text itself. One in a comment does not count, nor a parameter, `{{{Row|x}}}`. `set(name, value, Swallowed.Drop)` and `remove(name, Swallowed.Drop)` take them away all the
  same, which a template that rightly stands in itself needs; every other refusal holds then too. The value that is there may be set again.
- Rows that are commented out are not found, so they are not changed. scalawiki's `ListUpdater` changes them today (56 rows on 53 pages in
  one of the checks); the tool that takes its place will not.

## How it works

Two steps, as in MediaWiki:

1. **The preprocessor's step** reads templates, parameters, extension tags, comments, `<noinclude>` and its like, and headings.
2. **The inline and block steps** read the rest in the text between those nodes: links, then tags and styles, then tables and lists. A
   template inside a link is one unit there. An element does not begin in one parameter and end in another.

The prototype calls itself for each open element and overflows below 5,000 of them on a default stack, so stage 1 writes the reading anew
and keeps the prototype to compare with. The open elements are a stack in a loop, not calls of a method, and walking a tree is a loop too, so deep nesting cannot overflow the stack.
What never closes becomes text and gives its content to what surrounds it, so nothing is read twice. That a closing tag does not follow is
remembered, so many open `<ref>` cost no more than one.

The content of `<ref>`, `<poem>` and the other tags that hold wikitext is parsed as a text of its own, with spans in the page.

**Only what is asked for.** Links are read when somebody asks for a node or a link, a template's name is resolved once for each way it is
written, and `value` makes one value. On 1,650 monument lists one value of each row took 7.2 s of CPU time and 19.4 GB of allocation without
this and takes 1.9 s and 3.8 GB with it; on 45,679 Commons pages 3.8 s and 8.2 GB, and now 2.0 s and 3.4 GB. What is left is the tree. It is not worth a second way of reading without one: a tree lives as
long as its page is read, and collecting the garbage took 2 to 7 ms of 270 to 280 for 43 MB of text. Trees that are kept take about five times the
memory of their text, so a tool that reads many pages keeps the values.

**The module** is `wikitext/`, artifact `mediawiki4s-wikitext`, package `wikitext`. It depends on `model` only.

## Approaches

| | For | Against |
| --- | --- | --- |
| **Our own, by hand** (chosen by the owner) | agrees with MediaWiki, small, fast, no dependency | we look after it |
| Sweble, wrapped | exists, reads everything | hard to change, Java libraries, English configuration, changes commented rows as used |
| A parser library (cats-parse the best of three tried) | short for the simple part | the hard rules are hand-written anyway; slow or overflowing on hostile input |

## Stages

Each stage is useful alone and lands as its own pull requests.

1. **Templates and links.** The first step, wiki links, `WikiSyntax`, edits. Passes the suites' cases for these and the monument lists.
   The metrics bot's `AuthorField` moves to it. If `mediawiki4s-wikitext-sweble` (#121) has landed by then, the same pull request
   removes it, since both use the folder and the package `wikitext`; if not, `AuthorField` moves from its regular expressions.
2. **Inline markup.** Links to the web, bare addresses, entities, HTML tags with attributes, bold and italic. Completes mwparserfromhell's
   suite but for tables.
3. **Blocks.** Tables, lists, rules, preformatted lines. Completes both suites. scalawiki's `WlxTableParser` needs of it a
   page's first table: the texts of the first row's header cells, and each later row's cells as texts, cut of blanks.
   Tables and lists are now a reading of their own beside the tree, [designed apart](2026-12-30-wikitext-tables-lists-design.md).

`WikiSyntax` from a wiki needs `extensiontags`, `functionhooks`, `variables`, `magicwords` (the words for the last two, with their case rule) and `protocols` of
`meta=siteinfo`, which the binding does not read yet: a small pull request before stage 1.

## Tests

**What "passes" means.** The two suites contradict MediaWiki in places, so all of their cases cannot pass as written while MediaWiki
decides. Every case is run and either passes, or stands in a table of exceptions with its reason and what MediaWiki 1.47 gives. A case that
fails and is not in the table fails the build, and so does an entry that is no longer needed. The table is part of each pull request's review.
A case that needs what a later stage reads stands in a second table, "not yet", with its stage; that table is empty after stage 3.

| Suite | Now, with the prototype | At the end |
| --- | --- | --- |
| mwparserfromhell, tokenizer, 580 cases | 292 of the 317 that need only templates, tags, headings and links | all, but for exceptions: about 20 are known, most of them comments never closed, odd headings and links without a target |
| Sweble, `swc-parser-lazy`, the expected trees (about 255) | numbers of templates and parameters in all 242 compared | the same elements, with the same targets, names, values and cells |

A case is compared through a small translation of our nodes into the suite's own form. Of Sweble's tests these are left out, since they test
what is not a goal: paragraphs, the moving of misplaced content in tables and the closing of badly nested tags (in those cases the tags
themselves are compared), its pretty printer, and the module `swc-engine`, which expands templates and writes HTML. Its test that a page is
printed back unchanged becomes ours for every text of both suites. mwparserfromhell's other tests are of its Python classes; what they say of
setting a parameter is written again as our own.

**The suites are not copied into the repository.** Their licences allow it (MIT, Apache 2.0), but Sweble's inputs hold whole Wikipedia pages
and talk pages with account names. They are fetched once at a pinned commit, checked by SHA-256 and kept in the cache folder, as the popular
bot's fonts are.

**MediaWiki as the judge.** A script, run by hand as the version scan is, compares whole trees with MediaWiki's preprocessor in a container:
the suites' texts, 30,000 or more made-up texts with a new seed each time, and a folder of pages. No difference is accepted in the first step.

**Saved trees.** So that every build compares with MediaWiki without Docker, about 3,000 made-up texts are kept in the repository with
MediaWiki's trees, one readable case a line, at most 2 MB, with the version that gave them. Only the script writes that file. A made-up text is
valid nested markup from a generator, broken in one or two places; of the 30,000 random ones of the note only 3,326 hold a whole template. The
kept ones cover each kind of element and each pair of kinds, and every text on which a parser of the note disagreed with MediaWiki. A text
that finds a bug is added.

**The pages.** Before stage 1 is merged MediaWiki and the parser read whole wikis, and MediaWiki judges every page: the Ukrainian Wikipedia,
the other wikis that the metrics registers name (among them the Ukrainian Wikisource, whose scanned pages have marks no Wikipedia has), and all
file pages of Commons that the metrics bot has read. The owner asked for this on 2026-12-26 in place of a sample; the prototype's run of that
day is in the note. The pages are read with a reader of page text in `mediawiki4s-dumps`, which has a design of its own (scalawiki's reader is
to be ported). For other languages also random pages of the English, German, French, Polish, Russian, Chinese and Arabic Wikipedias and a
Wiktionary, and pages chosen for being hard (the longest, the most templates, the deepest nesting, brackets or comments that do not close,
those that the wiki's Lint reports list).

That tree has no links, tables or styles. Links are judged by what MediaWiki records for a page (its links, files and categories) after the
templates are taken out, as in the note: stage 1 has to explain every page of the 10,000 that differs. In stages 2 and 3 addresses are judged
by the recorded external links, and the rest by the HTML that `parse` gives for the case; an exception's entry holds that HTML.

**The monument lists.** Before stage 1 is merged, on all pages that call `ВЛП-рядок` or `ВЛЗ-рядок` then:

- every row and parameter is MediaWiki's;
- every difference from scalawiki's own classes is one of the known kinds (numbering, commented rows, a name given twice) or is explained;
- a page without edits comes back unchanged, and after an edit only the edited spans differ.

The prototype meets all three on the 1,650 pages of 2026-12-26. The lists stay out of the repository; a made-up page with a row of each odd
kind is a fixture and runs with every build.

**The metrics bot.** The authors of the 41,857 file pages that the Sweble module was checked on are the same, or each difference is explained.

**Speed and hostile input.** Stage 1 needs no more CPU time than Sweble's preprocessor on the 5,000 pages of the note, and the whole parser no
more than Sweble's full parse. 100,000 openings of each kind that never close are read within a second on a default stack.

## Constraints

- Published, so under the compatibility policy after the first release. Stages 2 and 3 add cases to `Node`; its scaladoc and
  `docs/compatibility.md` say that it may grow and that a `match` needs a last `case _`, so the first release does not wait for stage 3.
  They also say that until the release with both stages a case may get new fields, such as a tag's attributes, so its fields are read by name.
- No account names in fixtures, tables of exceptions or messages.
- The code style rules, `compatCheck`, the smoke test, README and `docs/compatibility.md` as for any published module.

## Left to the builder

The names of node cases, the split into files, the exact form of the exception tables, and whether stage 1 finds links in the same pass.
