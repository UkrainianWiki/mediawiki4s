# The monument lists editor

An editor of the monument lists as tables. Run everything from this folder, with Node 26
(`npm ci --ignore-scripts`, `npm test`, `npm run check`).

## Finding broken rows

`editor/signs.ts` tells the signs that a list's markup is broken: a row that does not end, text
with no field, a field given twice, a photo written as a link or with a prefix, a lost `|`, a
misspelt field, brackets or references that do not pair, leftovers after a row, rows in a comment,
a table without its header, a start of a row that is no row, a row template's name with something
after it. `signsOf` gives each with its place, the piece as written and the fixes that mend
it, the safe one first; a fix is offered only where, tried on the row, its sign is gone and
none is new. `npm run broken` looks for them.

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
