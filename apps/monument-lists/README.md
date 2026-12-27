# The monument lists editor

An editor of the monument lists as tables. Run everything from this folder, with Node 26
(`npm ci --ignore-scripts`, `npm test`, `npm run check`).

`npm run dev` shows it in a browser on made-up lists; its bar has pages with conflicts, broken rows and items that differ from their
Wikidata items, and how a save ends. It reaches no wiki. It is not on any wiki yet.

What was decided and what is missing is in [DECISIONS.md](DECISIONS.md).

## Finding broken rows

`editor/signs.ts` tells the signs that a list's markup is broken: a row that does not end, text
with no field, a field given twice, a photo written as a link or with a prefix, a lost `|`, a
misspelt field, brackets or references that do not pair, leftovers after a row, rows in a comment,
a table without its header, a start of a row that is no row, a row template's name with something
after it. `signsOf` gives each with its place and the piece as written; `npm run broken` looks
for them.

`fixesOf(page, sign, config)`, asked when a sign's menu is opened, gives the fixes that hold when
applied to the whole page and read again: every other row is byte for byte as it was, none is
gone, the sign is gone (or swallows fewer rows) and none is new, and every word that would be lost
is told in `loses`. A fix of anything but an unclosed row that would leave its row without an end
is not offered.

Before the editor's own text is saved, `unmeant(before, after, meant)` (`editor/damage.ts`) tells
where it differs from what was meant, comparing text exactly and using none of the code that makes
the changes. `meant` has the shape of the changes (`applyChanges`' list may be given as it is):

- `set {row, field, to}`: the field has exactly `to` (without the blanks around it); every other
  parameter of the row is the same by name, order and exact text, and no text comes before or after
  them that was not there. The blanks after the `=` of a set field are the editor's own.
- `add {table, after, values}`: a new row with these fields in this order and nothing else.
- `delete {row}`: that row is gone, with its lines where nothing else is on them.
- `move {row, table, after}`: the row stands there, as it was but for the fields set.
- `after` is the point where the row goes in: behind the row of that number (right after its `}}`,
  or at the end of that line where only blanks and comments follow), before the first row of the
  table for `'start'`, at the table's end for `null`, behind the header of a table without rows.
  A new or a moved row brings the blanks before it on its line and one line end, after it or before
  it; these are the editor's own.

- `mend {at, from, to}`: the text `from` at `at` written as `to`, as a fix of broken markup or the
  person's own wikitext does; the mends come first, and the other changes speak of the rows they
  leave.

Everything else is the same text, and there are as many rows as before, less those deleted, plus
those added. The guard does not compare the place of a new field among a row's fields, the name of
the template of a new row, nor the line ends within a new row.

The editor's text to save comes from one function (`textToSave`, `editor/state/text.ts`), which
refuses it, naming the places, when `unmeant` finds anything.

A config is a file of `config/sources/` and, after it, the file of `config/more/` of the same name.
Its `rows` name further row templates in use; its `aliases` the names that are gone, which old
versions use and the finder alone reads.
The lists of one config are read at a time.

```bash
# What is broken now: the pages of a folder's *.jsonl, a {"title", "text"} a line
npm run -s broken -- config/sources/ua_uk.json config/more/ua_uk.json --pages {folder} > now.tsv

# Every version of the pages listed in a file (page ids or titles, a line each)
npm run -s broken -- config/sources/ua_uk.json config/more/ua_uk.json \
  --history {file} --api https://uk.wikipedia.org/w/api.php --out history.tsv

# Per kind: the edits, pages, mended, the median days until mended, over a year, not mended
npm run -s broken -- --summary history.tsv
```

`--history` only reads. It sends one request at a time with `maxlag=5`, waits when the wiki refuses,
and asks for no account name. Its User-Agent names the project page;
`MEDIAWIKI4S_USER_AGENT` overrides it. `--out` has a line for each edit that brought signs of a
kind: the revision, its time, the kind, how many, the ids of their rows (for a sign about what is no
row, of the row it stands by), the revision and time that mended them, and the page id. It is added
to page by page. The pages done are told in `{out}.done`, so a run that was stopped goes on; delete
both files to read the pages again.
