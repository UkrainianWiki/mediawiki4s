# Lists in HTML, links to the web, tags, bold and italic

Approved 2027-01-01, links to the web first.

What the parser does not read yet, but for rules (`----`) and preformatted lines. It finishes stage 2 of [the parser's design](2026-12-26-wikitext-parser-design.md#stages), and the lists of stage 3.

## Why

How often the markup is used, counted by patterns:

| | 225 articles of nine wikis, templates expanded | 1,563 project pages of the metrics bot, as people write them |
| --- | --- | --- |
| Lists in HTML | 301, in 118 articles | 9, in 5 pages |
| Links to the web | 1,945 | 6,767 |
| Tags but those of tables and lists | 19,681 | 3,983 |
| Marks of bold and italic text | 8,958 | 67,132 |

- **Lists in HTML** are for the expanded text of a page, as tables in HTML were. Of the 1,712 lists in MediaWiki's HTML of the 225 articles they are the 301 that we do not find.
- **Links to the web** are for both: which sources a page names, which addresses are dead. The metrics bot finds addresses in wikitext with patterns of its own today.
- **Tags, bold and italic** are asked for least: the bold name in the first sentence of an article, the `style` of a `<span>`.

**Not goals:** the tree of HTML that a browser makes of badly nested tags (the renderer has it), changing any of these, lists and links that a call would give.

## Approaches

| | For | Against |
| --- | --- | --- |
| **1. Readings beside the tree, each made when it is asked for** (chosen) | as `tables` and `lists` are; the nodes, their places and every program that goes over them stay as they are; who asks for none pays nothing | four more members of `Document`; what stands in what is told by places, not by children |
| 2. New kinds of `Node` | one tree for all, as mwparserfromhell has it | a text is cut into many more nodes for everybody; bold text and tags cross the borders of links and calls, so they fit no tree; MediaWiki's own tree, which ours is checked against, has none of them |
| 3. Out of the finished HTML | all rules are there | no places in the source, and it needs the renderer, which stands on the parser |

## What a caller sees

**1. Lists.** `Document.lists` gives those in HTML too, in the order of the text, also those in an item or a cell. `WikiList.isHtml` tells them apart, as `Table.isHtml` does.

- `<li>`, `<dt>` and `<dd>` end an open one of their list and need no end tag; a cell of a table around them keeps them in. Marks in a `<li>` make a list in that item, and a `<ul>` behind a mark is in the mark's item.
- What stands in a list but in no item, and a `<li>` outside any list, is in no item and is not given.
- `words` of an item leave out the lists in HTML under it, as they do those of marks. So the words of an item or a cell that holds one change.

**2. Links to the web.** `Document.webLinks: Vector[WebLink]`, at any depth, also in the values of calls, as `links` has them.

```scala
final class WebLink(val span: Span, val address: Span, val label: Option[Span]):
  def target: String        // without comments, its codes decoded, as MediaWiki links it
  def words: Option[String] // what a reader sees of the label
  def isBare: Boolean       // written without brackets
```

- Which protocols count comes from `WikiSyntax`, which has them already. Where an address ends, and which marks at its end are none of it, is decided in the renderer now: these rules move to `core`, and both use them.
- An address in a value of a call (`{{cite web|url=https://example.org}}`) is given, though only the template decides whether it becomes a link. It ends where the value does.
- `[https://example.org/{{a}} b]` has a call in its address: the link is given, and `target` has the call as it is written, as `Document.target` does for a link to a page.
- Not given: `RFC 1`, `PMID 1` and ISBNs, which Wikimedia's wikis do not link.

**3. Tags of HTML.** `Document.tags: Vector[HtmlTag]`, those that MediaWiki allows, each as it is written: `span`, `name`, `attributes: Map[String, String]`, `isEnd`. `HtmlTag.end: Option[HtmlTag]` is the end tag that belongs to it, found among the tags of its own siblings. Nothing is mended: a tag without an end has `None`.

**4. Bold and italic.** `Document.emphasis: Vector[Emphasis]`, each with `span`, `content`, `isBold` and `isItalic`, by the rules for `'''` in the renderer (`Quotes`, in `core` already), line by line. `<b>` and `<i>` are tags and not here.

Java gets the same four. Entities are not listed: `CharacterReferences` decodes them where a text is read.

## Order

One pull request each, and each useful alone. I would begin with **links to the web**: they are the only part that pages as written use much and that a program here needs now. Then lists in HTML, tags, and bold and italic last.

## How it is checked

- **Made-up cases** with MediaWiki 1.47's answers for every rule above, as for tables.
- **The 225 articles** against MediaWiki's HTML. To reach: all 1,712 lists with their items, all addresses in the order of the page, all bold and italic texts. What differs is mended or listed with its reason. A trial of the rules for lists found all 301 with the right number of items; it did not look at words or places.
- **The suites** of the two other parsers: their lines for a web link, a tag, attributes, bold and italic text and a list leave the "not yet" table, and each case passes or gets a reason.
- **The renderer** gives the same pages before and after its rules for addresses have moved.
- **The metrics bot:** no figure changes. Its own patterns for addresses are replaced in a pull request of their own, if at all.
- **Hostile texts:** 100,000 open tags, brackets, quotes and addresses; the time stays in proportion to the length.
- Who asks only for calls, links or tables is not slower.
