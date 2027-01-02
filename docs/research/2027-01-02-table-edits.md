# Edits of table cells against MediaWiki

Measured 2027-01-02 with MediaWiki 1.47.1 in the test container, Scala 3.9.0 and Java 21, for [the design of editing tables](../superpowers/specs/2027-01-01-editing-tables-design.md). What was decided is in [the parser's list of decisions](../../wikitext/core/DECISIONS.md#cells-of-tables-tablecellset). Rows are not edited yet.

The question: does `TableCell.set`, when it does not refuse, change that cell and nothing else of the page? The bar was that none is wrong.

## How it is compared

MediaWiki makes HTML of the page before and after the edit. Going down both pages, each difference has to lie in a cell (`<td>`, `<th>`, `<caption>`), and no more cells may differ than were set. Blanks outside of `<pre>` are not compared, and neither are numbers that count over the page: of footnotes, of links without a label, and in the ids of equal headings.

## Made-up cases

- **A table of layouts:** 34 small tables (marks of every kind, attributes, nested tables, HTML, lists, links and comments around the cell) times about 170 texts, each put in a cell with a text and in an empty one: 11,764 edits. 8,564 were made, none wrong. Of the 3,200 refused, MediaWiki changes more than the cell in 1,882, or the text is lost. The other 1,318 are refused though MediaWiki changes one cell only: most are texts that lose a part (`a | b` shows `b`) or leave a bracket, a comment or a tag open.
- **Pages by chance:** 120,000 made-up pages of tables, calls, tags and brackets that mostly do not match, one cell each. 71,060 edits were made. They were made with `Swallowed.Drop`. One differs elsewhere too: the cell had a `<ref>` that had taken the next cells, and with `Drop` they go.
- **Tables with calls that give rows:** the 58 tables of the design, whose templates are there. 39 edits were made and are right; 19 were refused as `OtherCalls`. With `Swallowed.Drop` those 19 are made too, and in 13 the rows that the calls gave are gone, as the name says.

The first runs of both showed faults of ours that `TableGuard` by itself does not see, since MediaWiki's HTML depends on more than where things stand. Each is now a test that failed first:

- in a line of HTML: a list, a `'''` without its end or a line's end in one cell that changes lists, marks or paragraphs of others;
- the indent of a table in a cell of an indented one, which MediaWiki takes for that of the outer one;
- a table without its end in the old text; one before a table in HTML, whose cells then have marks at the beginnings of their lines; one that a `</table>` ends in the line of a cell;
- a comment in the new text that one of the page would close, and a call whose name no page can have;
- a `<ref>` without its end that has taken other cells into the text.

### With the cell that was meant

The comparison above does not see which cell changed. A reviewer wrote another, with made-up pages of its own: it knows the table, row and column that was set, and looks there for the new value as MediaWiki shows it, and in all other cells for what stood there. Its pages mix tables of marks with cells in HTML, put cells of HTML in one line, nest tables, and lack ends. Seventeen sets of them, by chance: 288,023 edits on 206,788 pages, several on a page. None changes another cell, but for the last one below. 239 pages were told as different and were looked at:

- 220 by the list of footnotes at the end, where a `<ref>` came or went;
- 13 by a `==a==` put in at the beginning of a line, which is a heading there;
- two more by that list, which a table without its end in a `<ref>` takes in;
- two by a `'''` without its end, which shows a `'` in the cell that was set, and one by a `[https://…` in a line that had a `]` for it before, which shows a link there;
- one by `Swallowed.Drop`, which takes the cells that a call gave, as its name says.

The same values in the articles of the trial: 1,237 edits on 837 pages, three told. Two are such headings, and one is a `<references/>` that was put in and holds the list now.

The first runs showed wrong edits, each now a test that failed first:

- a cell in HTML of a table that begins with `{|`, whose `''` MediaWiki reads over the line, as between the cells of a table in HTML;
- a call with the end of a line in a value, before a `||`; a value that begins with a call behind a `|` that begins a line;
- a list whose line goes on behind its cell: after an indent left open, in a `<caption>` or `<blockquote>`, before a text between the rows; a cell that parts or joins the line of a list in a `<caption>`;
- a table in HTML in the line of an item, when its cell gets a second line or a list;
- the `]` of an inner link, a tag or a comment taken for the end of `[https://…`, also in the text that goes; a line's end set between the two; the two put in by two edits of one call;
- an `<i>` in the line behind a `''` without its end, or one that is open from a line before the table;
- a list with `:` after an indent left open, when the cell before it in the table ends with a list too.

`TableEditPropertySpec` holds the same for 5,000 pages by chance, with a comparison of its own.

## Real pages

Articles with a table from the dumps of 2026-12-01: every third one from the beginning of several files of each dump until there were 20,000. Crimean Tatar Wikipedia has 152 in all. On each table one cell by chance was set, and all edits of a page that do not overlap were made together. The value was by chance one of four: a word (`Zz0q`), nothing, a link (`[[Zz0q]]`) or a call (`{{Zz0q}}`). None has bold text, a list, a tag or a second line: for those there are the made-up cases. Templates are not there, so MediaWiki shows a call as a link; where a call stands in the attributes of a cell, it then shows the attributes as text, which has to stay as it is.

| Wiki | Articles | Edits tried | Made | Wrong | Refused | A line begins with a call | `<ref>` with other cells | `Page` | `Value` |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Ukrainian Wikipedia | 20,000 | 33,134 | 32,890 | 0 | 0.736% | 0.709% | 0 | 0.015% | 0.012% |
| English Wikipedia | 20,000 | 57,878 | 57,576 | 0 | 0.522% | 0.520% | 0 | 0.002% | 0 |
| German Wikipedia | 20,000 | 53,436 | 52,830 | 0 | 1.134% | 1.125% | 0.004% | 0.004% | 0.002% |
| Japanese Wikipedia | 20,000 | 53,963 | 53,517 | 0 | 0.826% | 0.819% | 0.002% | 0.002% | 0.004% |
| Crimean Tatar Wikipedia | 152 | 236 | 234 | 0 | 0.847% | 0.847% | 0 | 0 | 0 |
| **all** | 80,152 | 198,647 | 197,047 | 0 | 0.805% | 0.796% | 0.002% | 0.005% | 0.004% |

Nearly all refusals are of cells with a line that begins with a call, which `Swallowed.Drop` allows. The rest are broken or odd places: a stray `</div>` behind the last cell of a table in HTML, a `<noinclude>`, a `<ref>` without its end, a comment alone on its line.

The pages showed no wrong edit, but 371 cells that were refused without need when they were emptied: in `| class=c|a||b` nothing would be left between the `|` and the `||`, and MediaWiki would show `class=c`. Such a cell now gets a blank. The comparison itself first told of some edits that were right, and was mended: footnotes of a list written by hand, numbers in the ids of equal headings, and functions of extensions that the judge's wiki lacks, whose `|` it took for marks (they write an `f` there now).

Only 541 of the tables are in HTML, so the rules for those rest on the made-up cases. That the cell which changed is the one that was meant, and not another, this comparison does not see: the reviewer's does.

To see that the comparison finds what is wrong, 300 pages were spoiled after the edit, with a word, a cell or a row more in some cell, or a text behind the page. All 547 edits in them were told as wrong.

## Time

Processor time a page, the median of 15 rounds after 15, over 996 of these articles with 22,717 characters on average.

| Step | Time |
| --- | ---: |
| Reading the page and its tables | 0.51 ms |
| Reading the page and its links | 0.83 ms |
| `edited` with one cell | 1.92 ms |
| The same without the guard | 0.018 ms |
| `edited` with a parameter of a call | 0.014 ms |

So the guard costs about as much as reading the page with its tables and links once more, and the comparison. An edit of calls alone does not pay for it. Setting 60,000 cells of one page takes 2.9 s and putting them in 0.8 s: the time grows with their number. That was not so for a text with the end of a line in a page of many tables: the end of each was looked for back to the last `<` of the page. One such edit behind 20,000, 40,000 and 80,000 small tables took 1.2, 3.9 and 13.6 s, and takes less than 0.7 s each since all ends are found at once (`HostileInputSpec`). A list of 40,000 marks in one another in the cell, with 400,000 characters behind it in its line, took 199 s, as the rest of the line was read for each of them, and takes 0.2 s. A refusal of several edits costs a few readings more, to find the one at fault.
