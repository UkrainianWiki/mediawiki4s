# dumps/pageviews

`pageviews`: how often pages were read. `Dumps` counts one wiki's part of a `pageview_complete` file, `PageviewsApi` asks the analytics API (its 404 means no data). [The rules for all dumps](../CLAUDE.md) hold for the source, not for what is kept.

## Reading

- A file holds every wiki, sorted by name, and bzip2 blocks unpack alone. So `WikiSlice` finds the wiki by bisection with ranged reads and reads forward from there, never the whole file.
- **At most `Dumps.SiteConnections` (3) ranges at once at Wikimedia's host**, which may block an address that takes more. One semaphore holds for all files of a `Dumps`; more is refused there, and allowed for a mirror or a folder.
- The work on a block (cutting, parsing, packing) runs on the threads that unpack it. Only the lines that two blocks share and the sums are the calling thread's.
- There are no checksums, so `verify` changes nothing. A file that changes while it is read is `Replaced`.
- Failures are `PageviewsError`s. The address in an `Http` of `PageviewsApi.article` has the title that the caller asked for.

## What is kept

- `SliceStore`, not the source's folder, keeps two files for each wiki and dump file: the wiki's lines as they are, and their counts. A new way of counting raises `Format` and counts from the kept lines; the site is asked only for the file's version.
- Lines in the first form, `pageviews-lines-1`, are still read, never written: people have them.
- Both carry the file's version: the ETag at the site; size, time and inode number in a folder. So the same file at both counts as two, and only the last one read is kept.
- Kept lines that are damaged are removed: `counts` then reads the source, `lines` fails and its next call does.

`PageTable` holds millions of pages in a few arrays instead of objects, for the garbage collector's sake: keep it so.
