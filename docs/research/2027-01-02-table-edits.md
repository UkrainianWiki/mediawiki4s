# Edits of tables against MediaWiki

Measured 2027-01-02 with MediaWiki 1.47.1 in the test container, Scala 3.9.0 and Java 21, for [the design of editing tables](../superpowers/specs/2027-01-01-editing-tables-design.md). What was decided is in [the parser's list of decisions](../../wikitext/core/DECISIONS.md#cells-of-tables-tablecellset). Rows that are added and removed have [a section of their own](#rows).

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

The comparison above does not see which cell changed. A reviewer wrote another, with made-up pages of its own: it knows the table, row and column that was set, and looks there for the new value as MediaWiki shows it, and in all other cells for what stood there. Its pages mix tables of marks with cells in HTML, put cells of HTML in one line, nest tables, and lack ends. Seventeen sets of them, by chance: 288,048 edits on 206,797 pages, several on a page. None changes another cell, but for the last one below. 239 pages were told as different and were looked at:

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

## Rows

Measured on the same day, with the same versions. The question for `Table.addRow` and `TableRow.remove`: is the row that was meant the one that comes or goes, and does the rest of the page stay?

The comparison knows the table and the row. It takes the row that goes out of MediaWiki's HTML of the page before, and the new one out of that after, and what is left has to be the same page, blanks outside of `<pre>` and numbers over the page not counted. The new row has to show its texts, a cell for each.

### Made-up rows

The reviewer's pages by chance (above), with up to three edits each: rows added, rows removed and cells set. The last run, nine sets by chance with the code as it is: 145,859 edits on 100,839 pages (66,991 rows added, 57,758 removed, 21,110 cells set); 54,506 additions and 37,741 removals were refused. Two of its edits were told as different, both known gaps: a `<references/>` put in a table that is in a `<ref>`, and a list in a new row inside a link over several cells, whose `*` shows as text. Runs before it also told a fourth heading, which brings the table of contents.

The first runs showed wrong edits, each now a test:

- a row between two `|-` that end no row: two lines that are empty for MediaWiki meet, which gives a paragraph before the table;
- the last row with a mark in a table that has others in HTML, where MediaWiki then makes an empty one;
- a row in HTML behind a table that leaves its indent open, or before a text that stands in no cell;
- a list whose line goes on to a `<li>` without its end, a `<blockquote>` that begins in the line of a list, and a link in the label of a `[https://… ]` over several cells: faults of `TableCell.set` too;
- a cell without a text and without its end, set by one edit while another removes its row: the text stood outside of the table;
- a row with a `''` without its end in a cell in HTML, which ends an `<i>` left open before the table;
- a value with the end of a line in a line of HTML with marks of bold or italic, which MediaWiki then pairs otherwise: a fault of `TableCell.set` too;
- a row in a link `[[a|b</td>…c]]` that goes over two cells.

**Tables with calls that give rows:** in the 58 tables of the design a row was added below each row and each row was removed. Of 163 rows, 24 were added and are right; 126 were refused for a call between the rows, and 13 for one in a line of the cell above. 32 rows were removed and are right, and 131 refused as `OtherCalls`. With `Swallowed.Drop` those go too, and in 66 of them more goes than the row, since the call gave rows or cells.

`TableEditPropertySpec` holds the promise for 5,000 pages by chance, with a comparison of its own.

### Rows on real pages

The articles of the trial above. In each table with a row one by chance was removed, and one added, one time in four at the end and else below a row by chance. Each cell of it got a word, nothing, a link or a call.

| Wikipedia | Articles | Removals tried | Made | Refused | Additions tried | Made | Refused | Edits judged | Wrong |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Ukrainian Wikipedia | 20,000 | 33,132 | 30,761 | 7.16% | 33,132 | 31,639 | 4.51% | 62,400 | 0 |
| English Wikipedia | 20,000 | 57,874 | 46,147 | 20.26% | 57,874 | 49,534 | 14.41% | 95,681 | 0 |
| German Wikipedia | 20,000 | 53,430 | 48,919 | 8.44% | 53,430 | 50,490 | 5.50% | 99,409 | 0 |
| Japanese Wikipedia | 20,000 | 53,963 | 40,169 | 25.56% | 53,963 | 46,080 | 14.61% | 86,249 | 0 |
| Crimean Tatar Wikipedia | 152 | 236 | 225 | 4.66% | 236 | 228 | 3.39% | 453 | 0 |
| **all** | **80,152** | **198,635** | **166,221** | **16.32%** | **198,635** | **177,971** | **10.40%** | **344,192** | **0** |

Every edit that was made was judged, and none is wrong; footnotes were not part of that ([below](#footnotes-and-what-a-second-look-changed)). The Ukrainian, Japanese and Crimean Tatar articles were judged with an earlier state of the code; the last one makes and refuses the same edits in them, byte for byte.

The reasons for refusing, in percent of what was tried:

| | Allowed | A merged cell | A call between the rows | A line begins with a call | The grid is not whole | Other |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| A row added below another | 87.31% | 9.82% | 1.14% | 1.04% | 0.68% | 0.01% |
| A row added at the end | 96.39% | 0.74% | 1.02% | 1.17% | 0.68% | 0.00% |
| A row removed | 83.68% | 14.21% | 0.00% | 1.20% | 0.68% | 0.23% |

"A merged cell" means that it covers the row, or the place of the new one, together with another row. Such a refusal is no lack: the cells of other rows would move.

**Is a list of templates that give no rows worth it** (`givesNoRows` in the design)? Not now. It could help only where a call stands between the rows or begins a line: 4,331 of 198,635 additions (2.2%) and 2,387 of as many removals (1.2%), and only for those of the templates that really give no rows, so these are upper bounds.

**Does the comparison see faults?** In 300 pages (304 cases) the page after each edit was spoiled on purpose: all 304 were told as wrong.

### Footnotes, and what a second look changed

**The wiki of the trial above had no Cite,** so nothing above says that footnotes stay whole: a `<ref>` was a tag like others there. A reviewer found that a row with the only text of a named footnote went though others used its name, which then show an error. `TableRow.remove` and `TableCell.set` refuse that now, and the same rows were tried again, with one cell by chance set in each table too:

| | Tried | Refused for a footnote |
| --- | ---: | ---: |
| A row removed, by all edits of the trial | 198,635 | 1,142 (0.57%) |
| A cell set to a word | 198,635 | 595 (0.30%) |

With that 16.89% of the removals are refused instead of 16.32%. Apart from footnotes, two removals and two additions more are refused. These edits were counted and not judged again: what is made was made before too.

**Judged with Cite:** a sample by chance from four Wikipedias, with a page for each template that shows all its values, and with the change put in by force where it is refused. New errors of Cite on the page after:

| | Judged | With a footnote that lost its text | With another new error |
| --- | ---: | ---: | ---: |
| Refused | 210 | 207 | 0 |
| Made, where a footnote with a name goes | 132 | 0 | 7 |

The three refused without an error have the other use in a value of a template that did not show it in the test. The 7 are of the German Wikipedia: the text stands in `<references>`, and the last place that used it went. That happens to 190 of the 198,635 rows (127 of them German) and is a known gap.

The second look found more, in broken pages by chance and by hand. Each is a test now:

- a `|-` with attributes that a cell in HTML without its end had taken, or that waited for a cell behind a caption: the next row lost or got them. The parser now reads the attributes as MediaWiki does, and so sees it;
- two empty lines between the rows of a table in HTML: whether MediaWiki makes a paragraph of them depends on the line before. Edits of rows there are refused, and so are texts with the end of a line;
- a text in no cell right before a row in HTML that goes, a call between rows behind another text, and a text in the line of a call that `Swallowed.Drop` takes.

Four more sets of the made-up pages above, 35,725 pages with edits, have no wrong one. The reviewer's own pages are broken further. Of about 5,800 with edits in a set 1 to 6 are still wrong, each with several faults at once. In sets with many calls that have the end of a line in a value without a name it is 35 to 38 of about 5,700, nearly all since what stands behind such a call in its line is no cell for MediaWiki: a known gap of cells.

### Time of rows

Processor time a page, as above, over 931 articles of the Ukrainian Wikipedia with 33,728 characters on average. The machine was busy with the trial, so only the relation of the numbers counts.

| Step | Time |
| --- | ---: |
| `edited` with one cell | 4.48 ms |
| `edited` with a row added | 4.61 ms |
| `edited` with a row removed | 4.52 ms |
| Making the edit that adds a row | 0.29 ms |
| Making the edit that removes one | 0.01 ms |

`HostileInputSpec` adds 20,000 rows to a page and removes as many, in one table and in many, with marks and in HTML: each takes 4 to 10 s, and the time grows with their number.
