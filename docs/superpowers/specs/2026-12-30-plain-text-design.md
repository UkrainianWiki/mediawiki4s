# The plain text of an article

Status: proposed 2026-12-30, awaits the owner. The plan is written once this is approved.

## Why

Search, statistics of language, training data and reading aloud need what an article says, without markup, boxes and footnotes. The wikitext modules give a page's HTML and its templates, and no text. The Java library JWPL, whose users our Java modules are for, [offers it](https://github.com/dkpro/dkpro-jwpl/blob/master/dkpro-jwpl-api/src/main/java/org/dkpro/jwpl/api/sweble/PlainTextConverter.java), but drops every template, and with it numbers with units, dates, words in other languages and quotations in the middle of a sentence.

**Goals:** the text that a reader reads, sentence after sentence, with the templates' words in it; from a dump, without a network; the same in Scala and Java; a yardstick that is not ours.

**Not goals:** sentences or words cut apart, a language model's format, a summary, links with their places in the text (a follow-up if someone asks), Markdown.

**What would make it a failure:** a hole in a sentence that nothing tells of.

## How MediaWiki does it

The extension TextExtracts answers `prop=extracts&explaintext=1`; our binding for it is `wikimedia.Extracts`. At 1.47 it

1. takes the page's HTML and removes elements by a list of selectors: tables, every `<div>`, figures, galleries, `sup.reference`, `ol.references`, `.error`, `.noprint`, `.nomobile`, `.noexcerpt`, `.sortkey` and a few more. Wikimedia adds `.metadata`, three classes of coordinates and `#coordinates` (`https://noc.wikimedia.org/conf/InitialiseSettings.php.txt`, 2026-12-30);
2. takes the text of what is left, with a mark before each heading, no-break spaces as spaces and at most one empty line;
3. writes headings as `== … ==`, as a plain line or as marks, and cuts to the introduction, to a number of characters or sentences when asked.

It has known faults: a heading whose section had only a table stays with nothing under it, and an item of a list looks like a paragraph. Our own container has the extension, so its answer to any page can be saved.

## Approaches

| | For | Against |
| --- | --- | --- |
| **1. From our HTML, as TextExtracts does (recommended)** | right wherever our HTML is; templates, modules and lists are done already; can be compared with MediaWiki byte for byte | needs the templates; costs a page's rendering: 62 ms at the median of 957 Ukrainian articles, in the measurement of `docs/research/2026-12-27-wikitext-lua.md` |
| 2. From the wikitext's tree, templates dropped | fast, needs nothing but the text | holes in sentences; the parser reads no tables, lists, bold or HTML tags yet |
| 3. Ask the wiki | nothing to build: `wikimedia.Extracts` | a request for each page, not from a dump, no pages of one's own |

Approach 1 gives most of 2 as well: with a source that knows no pages, each template is left out and told as a problem. It is slower than 2 would be, and needs no new parser.

## What it looks like

```scala
val page = renderer.render(title, text, now, state)
val article = page.plainText(TextRules.Extract)

article.text                       // all of it
article.introduction               // what stands before the first heading
article.sections                   // Vector(TextSection(level, heading, text)), as they follow each other
page.problems                      // what may be missing in it
```

It is part of `mediawiki4s-wikitext-html`, a method of `Rendered`: the page is there already, and who wants both HTML and text renders once. In Java it is `rendered.plainText(…)` of the rendering module.

Two sets of rules, each a value that a caller can change:

| | `TextRules.Extract` | `TextRules.Reading` |
| --- | --- | --- |
| For | the same answer as the wiki's | reading and analysis |
| Selectors | TextExtracts' and Wikimedia's | the same, but a `<div>` stays unless a class says that it is not text (`navbox`, `infobox`, `thumb`, …) |
| Lists | items as lines | items as lines with `- ` or their number |
| Tables | removed | removed; with `tables = true`, a line for each row, cells parted by a tab |
| A heading with nothing under it | stays | goes |
| Formulas | the letters of the MathML | the formula as it was written, `$E=mc^2$` |
| Footnotes, pictures, galleries | removed | removed; captions with `captions = true` |

`Extract` is the yardstick and the default, `Reading` is what most callers are told to use in the README. The class names of `Reading` are those that wikis share; a caller adds a wiki's own.

What we could not expand stands in the HTML as it is written, in `mw4s-unsupported`. **It is removed from the text by both sets**, and `problems` tells of it, since `{{…}}` in a sentence is worse than a gap that is told.

## Parts

| Part | What it does |
| --- | --- |
| the selectors | tag, class, id, and tag with class: what TextExtracts' list needs, no other CSS |
| the walk | once over the tree that `PlainTree` reads from our HTML, without recursion, so that a hostile page cannot end it |
| the rules | the two sets above, as data |
| the sections | cut at the headings that `Rendered.sections` has |

## How we know it is right

- `Extract`: pages saved from the container's TextExtracts, made-up ones for each selector and each kind of block; then the 200 Ukrainian articles and those of the nine wikis, which are there with their templates, compared with the container's answer. Anything that differs is ours or is explained.
- `Reading` has no judge. It has cases by hand, and rules that hold for every page: no `<`, `{{` or `[[` that the page does not show; every word of `Extract` that is in no table or `<div>` is there; the order is that of the page. Thirty articles in Ukrainian, English and Arabic are read by a person beside the page.
- Time and memory for the longest page beside its rendering: the text is meant to add less than a tenth.

## In what order

One pull request: `Extract` with its sections, then `Reading`, then the README of the module. It can start once the image maps and small gaps are merged; formulas (`$…$`) follow when those are. Java gets it with its rendering module.

Later, if wanted: `prop=extracts` from our own server; a command in `mwx`-like form that writes the texts of a whole dump, one page a line.
