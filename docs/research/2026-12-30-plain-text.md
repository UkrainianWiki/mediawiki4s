# The text of articles: the module against TextExtracts

2026-12-30. How `Rendered.plainText` of `mediawiki4s-wikitext-html` ([plan](../superpowers/plans/2026-12-30-plain-text.md), [design](../superpowers/specs/2026-12-30-plain-text-design.md))
was compared with MediaWiki's extension [TextExtracts](https://www.mediawiki.org/wiki/Extension:TextExtracts), and what the text for reading was looked at with. What the module decides is in
[its list of decisions](../../wikitext/html/DECISIONS.md#the-text-of-an-article-text).

## Conditions

MediaWiki 1.47.1 with TextExtracts of its branch REL1_47 in a container, with the classes that Wikimedia's settings leave out. 465 articles: 200 of the Ukrainian Wikipedia, 25 each of nine wikis
(the Arabic, English, French, German, Japanese, Polish and Ukrainian Wikipedia, the English Wikivoyage and Wiktionary) and 10 each of four that nothing was made for (the Dutch, Hindi and Spanish
Wikipedia, the German Wikivoyage). For each there is the HTML that MediaWiki 1.47.1 made of the page, and ours of the same text with the same templates, modules and items.

The judge was asked through the classes of the extension (`ExtractFormatter`, and the private methods of `ApiQueryExtracts` that cut the introduction), not through `prop=extracts` of a wiki. It got the HTML of the
page as it is viewed, from which `docker/wikitext/Truth.php` had taken the `<div>` that the skin puts around each heading, since the extension reads the page before that. One difference to a live wiki was read in the source of the
extension and not run: with `exintro=1` alone it cuts the HTML at the first heading, one inside a table too, before it leaves the table out, so its introduction may be shorter than ours.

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
- A review then found that it left out parts of the article that only an extract does without (the sound of a word, the legend of a chart), read powers as other numbers, and put the cells of tables under a wrong heading. After
  that 16 of the 465 pages (3.4%) have another text: 10 have raised characters, three have words again that were missing (two French ones the mark `(en)` of a link, a Japanese one the sound of a name), one Dutch page has a legend with its heading,
  one lost two warnings of the citation module, and one has the source of a quotation on a line of its own. With tables and captions 45 pages have another text.
- Thirty articles, ten each of the Ukrainian, English and Arabic Wikipedia, were looked at beside their page: beginning and end of each, the outline of seven of the longest, and samples of what was left out: infoboxes, footnotes, notices, navigation, tables, captions and hidden words. A program then looked for every
  paragraph and item of a list of 25 characters or more outside these: none was missing.

The text for reading is about as long as the extract: 99% of its length at the median, 92% to 104% for the middle eight tenths. It loses footnote lists and boxes, and gains the marks of lists and what stands in a `<div>`.

What still reads oddly: a sentence that ends in a colon where its table was left out, and a notice without a class of its own (Dutch disambiguation pages).

### Tables

A second program, which knows nothing of the module, laid out the 150 tables of the class `wikitable` on these pages that are in no other table; 46 of them have cells over several columns or rows. Of their 2,548 rows with words, 2,542 (99.8%) have
the same words under the same columns in the text with tables. The other six differ by that program: it does not read `rowspan="4}"` as a browser does (three rows), has no brackets around the reading of a character (two), and leaves out a mark by its class that is no footnote (one).

## Time and memory

On a loaded machine (load above 20 on a shared computer), Java warmed up, the 200 Ukrainian articles, each the middle of five times. They are to be read as shares, not as times of the module.

| | rendering | `Extract` | `Reading` |
|---|---|---|---|
| all 200 pages | 76.1 s | 0.34 s (0.4%) | 0.30 s (0.4%) |
| a page at the median | 293 ms | 1.06 ms (0.4% of its rendering) | 1.02 ms (0.4%) |
| the longest page, 993,000 characters of HTML | 1,503 ms | 42 ms (2.8%) | 26 ms (1.7%) |

Both take about 45 MB of short-lived memory for the longest page. The design asked for less than a tenth of the rendering. Hostile pages (hundreds of thousands of nested tags, items or codes) have tests of time and of depth: `HostileTextSpec`.
