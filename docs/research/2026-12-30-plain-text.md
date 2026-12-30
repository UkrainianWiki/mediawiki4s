# The text of articles: the module against TextExtracts

2026-12-30. How `Rendered.plainText` of `mediawiki4s-wikitext-html` ([plan](../superpowers/plans/2026-12-30-plain-text.md), [design](../superpowers/specs/2026-12-30-plain-text-design.md))
was compared with MediaWiki's extension [TextExtracts](https://www.mediawiki.org/wiki/Extension:TextExtracts), and what the text for reading was looked at with. What the module decides is in
[its list of decisions](../../wikitext/html/DECISIONS.md#the-text-of-an-article-text).

## Conditions

MediaWiki 1.47.1 with TextExtracts of its branch REL1_47 in a container, with the classes that Wikimedia's settings leave out. 465 articles: 200 of the Ukrainian Wikipedia, 25 each of nine wikis
(the Arabic, English, French, German, Japanese, Polish and Ukrainian Wikipedia, the English Wikivoyage and Wiktionary) and 10 each of four that nothing was made for (the Dutch, Hindi and Spanish
Wikipedia, the German Wikivoyage). For each there is the HTML that MediaWiki 1.47.1 made of the page, and ours of the same text with the same templates, modules and items.

## `TextRules.Extract`

| what | pages with exactly the text of TextExtracts |
|---|---|
| our text of MediaWiki's HTML: whole text, the same with plain headings, introduction | 465 of 465 (100%) |
| our text of our own HTML: whole text | 462 of 465 (99.4%) |

The first row is of this code alone; the introduction is compared without the blanks at its ends. In the second row the HTML of 43 pages (9.2%) is not that of MediaWiki to the byte, and 40 of them have the same text all the same.
**The other three (0.6%) lack what a call would have written that the renderer left unexpanded**: a mark that a statement is out of date, a box with a satellite picture whose place is an empty line, and
the number of a wiki's users. A variable or a message that the source of this run did not have stopped each call, which the problems of the page tell. No page differs by the rules of the text.

One thing was found on the way: TextExtracts sees the page before the skin puts a `<div>` around each heading, while the HTML of a page as it is viewed has it. Read by the letter of its rules, the viewed HTML loses all headings.

## `TextRules.Reading`

It has no judge. Its rules were held to pages in three ways:

- The classes of boxes were counted in the HTML of the pages of the 13 wikis above. A class is in the list when what it holds is no text of the article.
- What the style sheets of templates on these pages hide was counted afterwards, and the classes that held words were added. This changed the text of 2 of the 465 pages: the warnings of the citation module and a medical notice.
- Thirty articles, ten each of the Ukrainian, English and Arabic Wikipedia, were looked at beside their page: beginning and end of each, the outline of seven of the longest, and samples of what was left out: infoboxes, footnotes, notices, navigation, tables, captions and hidden words. A program then looked for every
  paragraph and item of a list of 25 characters or more outside these: none was missing.

The text for reading is about as long as the extract: 99% of its length at the median, 92% to 104% for the middle eight tenths. It loses footnote lists and boxes, and gains the marks of lists and what stands in a `<div>`.

What still reads oddly: a sentence that ends in a colon where its table was left out, a notice without a class of its own (Dutch disambiguation pages), and `106` for 10<sup>6</sup>.

## Time and memory

On a loaded machine (load above 19 on a shared computer), Java warmed up, the 200 Ukrainian articles, each the middle of five times. They are to be read as shares, not as times of the module.

| | rendering | `Extract` | `Reading` |
|---|---|---|---|
| all 200 pages | 63.5 s | 0.20 s (0.3%) | 0.37 s (0.6%) |
| a page at the median | 253 ms | 0.66 ms (0.3% of its rendering) | 1.18 ms (0.5%) |
| the longest page, 993,000 characters of HTML | 899 ms | 28 ms (3.1%) | 46 ms (5.1%) |

Both take about 44 MB of short-lived memory for the longest page. The design asked for less than a tenth of the rendering. Hostile pages (hundreds of thousands of nested tags, items or codes) have tests of time and of depth: `HostileTextSpec`.
