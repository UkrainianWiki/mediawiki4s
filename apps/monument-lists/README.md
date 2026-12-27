# The monument lists editor

An editor of the monument lists as tables. Run everything from this folder, with Node 26
(`npm ci --ignore-scripts`, `npm test`, `npm run check`).

`npm run dev` shows it in a browser on made-up lists; its bar has pages with conflicts, broken rows and items that differ from their
Wikidata items, and how a save ends. It reaches no wiki. The editor is not on any public wiki yet; how it is put on one is below.

What was decided and what is missing is in [DECISIONS.md](DECISIONS.md).

When a saved change gave a monument another ID, the editor offers to change it on the pages of its photos too, on Wikimedia
Commons and on the list's wiki. The person ticks the pages, and each is an edit of their own account.

## On a wiki

`npm run build:gadget` writes `dist/gadget/`:

| File | What it is | Size (gzip) |
| --- | --- | --- |
| `loader.js` | runs on every page view of whoever has it: the button "Edit the list" on a page with a list | 7 KB (4 KB) |
| `monument-lists.js` | the editor, loaded by a click | 530 KB (156 KB) |
| `monument-lists.css` | its styles | 32 KB (6 KB) |

The button is there for a signed-in reader (not a temporary account) who views the current text of
a wikitext page that they can probably edit, in a namespace of the lists of `config/`, when it uses
one of their row templates. The last is one request to the wiki; on any other page nothing is asked.
Vue and Codex are the wiki's own (`vue` and `@wikimedia/codex`). The editor lies over the page, whose
place, focus and scroll come back when it is closed; after a save, or one that no answer came to,
the page is read anew. While the wiki's own editing of the page is open, a click only says to finish
that first. In a frame of another page there is neither the button nor the editor.
`{page}#monument-lists` opens the editor at once, `#monument-lists={id}` at the first row with that
id; when the address comes to name another id, the open editor goes there.

**Browsers.** The editor runs in Chrome and Edge 110, Firefox 115, Safari 16 (on iOS too) and newer. In
an older one the button is there and a click says so; the loader itself runs wherever MediaWiki 1.47
runs scripts. `gadget/bundle/floor.ts` names what is newer, and a test looks for it in the built files.

**Step by step,** for an editor of the lists of Ukrainian Wikipedia, in English and Ukrainian: [INSTALL.md](INSTALL.md).

**As a script of one account.** A line in `common.js` that loads a page of somebody else gives that
person the use of one's account: whatever they write there runs with all its rights, now and after
every later change. So the three pages are to be one's own, made of files that one has built.

First the files, in this folder: `npm ci --ignore-scripts`, then `npm run build:gadget`.

Then three pages with their text, whole and unchanged, under one's own user page (a page whose name
ends in `.js` or `.css` can be edited by its owner and the interface administrators alone):

- `User:{name}/monument-lists/loader.js`
- `User:{name}/monument-lists/monument-lists.js`
- `User:{name}/monument-lists/monument-lists.css`

and these lines in `User:{name}/common.js`, as they are, since the wiki puts the name in, whatever
signs it has:

```js
mw.loader.using( 'mediawiki.util', function () {
	mw.loader.load( mw.util.getUrl( 'User:' + mw.config.get( 'wgUserName' ) + '/monument-lists/loader.js',
		{ action: 'raw', ctype: 'text/javascript' } ) );
} );
```

Afterwards, signed in, a page with a list has "Edit the list" among its actions, and a click puts the
editor over the page. Where the button stands is the skin's affair:

- Before "View history" in the older Vector, MonoBook, Timeless and a wide window of Vector 2022.
- In Vector 2022 in a window of about 1120 to 1400 px, as many laptops have, in the tools at the side
  ("Tools", "Actions"), where the skin itself moves what its bar has no room for; under 720 px in
  the menu "More".
- In Minerva an icon among the others, the last of them; in a wide window with its text.

Other pages look as before. Where it is missing, reload the page past
the browser's cache; a click that fails says so, and the browser's console has why after
`monument-lists:`.

To take it out, remove those lines from `common.js`: nothing of it runs any more. A page seen before
may still show the button until it is reloaded past the browser's cache. The three pages may then be
blanked or deleted. Changes not saved, and photos whose id is still to be changed, stay in the browser,
under names that begin with `monument-lists:` and `monument-lists-photos:`, until its data of the wiki are cleared;
`monument-lists-photos-last` is the time of the last edit of a photo.

The names of the three files must stay as they are, since the loader finds the others beside itself.
Where it cannot tell its own address, `mw.config.set( 'monumentListsFrom', '{address of loader.js}' )`
before it says it. A new version of a page may take five minutes to be seen, as browsers keep these
files so long. The loader and the editor do not compare their versions: change the three pages together.

**As a gadget.** ResourceLoader loads the files, and the loader fetches nothing itself. In
`MediaWiki:Gadgets-definition`, with the files as `MediaWiki:Gadget-{file}`:

```
* monument-lists[ResourceLoader|dependencies=mediawiki.util,mediawiki.api]|monument-lists-loader.js
* monument-lists-editor[ResourceLoader|hidden|dependencies=vue,@wikimedia/codex,mediawiki.api,mediawiki.ForeignApi]|monument-lists.js|monument-lists.css
```

`loader.js` becomes `MediaWiki:Gadget-monument-lists-loader.js`. The second gadget must keep its name,
by which the loader finds it.

Only interface administrators can save these pages. MediaWiki 1.47 asks them for the password again
when they signed in over an hour ago, in a window of its own, which a browser may block; a bot gets
the error `reauthenticate`. Whoever wants the gadget then switches it on in the preferences, under
"Gadgets".

**What the wiki must have:** its own `vue` and `@wikimedia/codex`. It was tried with MediaWiki 1.47.1 and
Codex 2.7.0, which that brings, and 2.9.0. Where they lack something that the editor uses, a click says so.

**On a wiki for trials**, in `common.js` before the lines above:

```js
mw.config.set( 'monumentListsPlaces', {
  wiki: 'uk.wikipedia.org', // whose lists the wiki has, by the name in config/
  commons: '{address of an api.php}',
  wikidata: '{address of an api.php}',
  borders: '{address that answers as maps.wikimedia.org/geoshape}'
} );
```

The namespace of templates must have the name that the country's file in `config/` knows: a Dutch list
does not open on a wiki in Ukrainian. For the gadget `common.js` is early enough too, but not with
`?debug=1` or `2` in the address: then the gadget runs first, and there is no button.

## Adding a country

A country's lists are two files of `config/` and a few lines of code, where their rows are templates
and the [monuments database](https://commons.wikimedia.org/wiki/Commons:Monuments_database) knows
them. Its name below is `{country}_{lang}`.

1. **The source,** `config/sources/{country}_{lang}.json`: the file of that name from the database's
   configurations, unchanged, named in [its README](config/sources/README.md). It gives the wiki (by
   `lang` and `project`), the namespaces, the row and header templates, the fields and the id. A source
   without a `rowTemplate` is refused, and so is one whose `primkey` no field goes to.
2. **What it does not say,** `config/more/{country}_{lang}.json`; `{}` will do at first, and
   `MoreConfig` in `config/lists.ts` names every key. For a real list:
   - `prefixes`, `filePrefixes`, `categoryPrefixes`, `displayOptions`: what the wiki calls templates,
     files and categories, and the words that say how a file is shown;
   - `fields`: a `label` for each, in the wiki's language and English, and a `kind` or `choices` where
     the source's `dest` does not tell them;
   - `nameField`, the monument's name, else the first column of text; `columns`, `order`;
   - `bounds`, without which a latitude or longitude is only held against the globe's;
   - `photoTemplates`, by all their names, the templates that hold the id on the pages of photos and categories, and `areaField`,
     the field with a sight's area in hectares; without the first no photos are offered after an id was changed;
   - `idPattern`, `wikidataPrefix`, `summaryTag` and the rest, each only where the country has such.
3. **`config/lists.ts`:** import both files and add `listConfig(…)` of them to `countries`. Where two
   lists of one wiki share a row template, the first is taken.
4. **The tests:** add the country to the table of name fields in `editor/ui/names.test.ts` and to the
   languages of labels in `config/lists.test.ts`.
5. **A trial over real pages.** Save some as `*.jsonl`, a `{"title", "text"}` a line, outside the
   repository, and run

   ```bash
   npm run corpus -- {folder} config/sources/{country}_{lang}.json config/more/{country}_{lang}.json
   ```

   It only reads. It changes a value of every sound row and puts it back, counts the rows with a
   problem, names the pages that do not give their text again, and lists the fields that neither file
   names; those in use go into `added`. `npm run broken` (below) looks for broken markup.
6. **The script:** `npm run build:gadget` again; the button's namespaces and templates come from
   `config/`.

The editor's own texts are in English and Ukrainian, and readers of other languages get English. A
further one is a file of `editor/i18n/`, named in `editor/i18n/messages.ts`. A pair of coordinates
typed or pasted is read with the sides `N`, `S`, `E`, `W` and their Ukrainian letters, no others.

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
