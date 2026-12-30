# dumps/history

`dumpsHistory`: Wikimedia's monthly [edit history files](https://dumps.wikimedia.org/other/mediawiki_history/readme.html). `HistoryFiles` finds and downloads them, `HistoryStore` reads the folder without the site, `HistoryPart` gives the edits. [The rules for all dumps](../CLAUDE.md) hold, with these differences.

## Files

- A `Site` must keep files, else it is an `IllegalArgumentException`: a file is always downloaded whole, over a gigabyte at times.
- The set is made anew each month and the site keeps the newest two versions, so whoever needs an old figure again keeps the file.
- **There are no checksums.** A download is checked by its length, listed or announced, and refused without either; `verify` changes nothing. `HistoryFiles.file` replaces a kept file of another size than `part.size`.
- `HistoryStore.file` checks nothing, and a file put there by hand is read as it is: a damaged one fails at each read until somebody deletes it. A file cut exactly between two bzip2 streams, and a version that is still being copied into a folder, are not noticed.

## Reading

- One pass on the caller's thread (commons-compress, not `Bzip2`), in the order of time, up to the first row at or after `until`. `revisions` counts the deleted edits, `edits` gives them too.
- **What does not read in a file is `Damaged`, never skipped:** a file cut short; a row with another number of columns, of another wiki, with a time that does not read or out of order; inside the span any value that is used. Of a row outside it only the first four are looked at.
- `seen` is told of bytes at each buffer, never at each row.
- A version covers up to `HistoryVersion.until`. Its files hold some edits of the first day after, not all: do not count them.

## What a row says

- Names, titles and what is hidden are those of the version's time, not of the edit's. A `DeletedRow` may have the title of the edit's time: `titleIsOfEditTime`.
- `None` has several meanings. `hidden` tells a hidden user or summary from one that the file does not give; `namespace` and `title` are `None` together for a page known by its id only; many deleted edits of 2004 to 2007 have no `page`.
