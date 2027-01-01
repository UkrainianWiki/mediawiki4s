# dumps/pages

`dumpsPages`: the newest text of every page, from Wikimedia's [content file exports](https://wikitech.wikimedia.org/wiki/MediaWiki_Content_File_Exports). `PageDumps` finds a `PageRun`; `PageFile` reads a file that the caller has. [The rules for all dumps](../CLAUDE.md) hold; [DECISIONS.md](DECISIONS.md) has the known gaps, [the design](../../docs/superpowers/specs/2026-12-26-dumps-page-text-design.md) the reasons.

## Files

- **`pages-articles` is never read in place of the exports.** A wiki without them is a `NoFile` that names it, not an empty list. `PageFile` reads such a file when the caller gives it one.
- A download is checked by size and SHA-256, and used again while the kept `SHA256SUMS` and the size are the site's. A streamed file is checked at its end, so its `Mismatch` comes after its pages.
- **In a `Folder` a file cut short is not noticed before it is read:** `SHA256SUMS` lists no sizes, so without `verify` only a file that changed since the run was opened is a `Mismatch`. `PageFile` compares nothing.
- **One thing at a time:** a function given to a read that streams must not ask the same `PageDumps` or its run, `head` included. It would wait for itself, so it is an `IllegalStateException`; `ReadThreads` tells whose threads a read waits for.

## Reading

- `PagePieces` cuts the unpacked text after `</page>`, `PageXml` reads each piece by itself. In `fold` the same threads unpack and read, whichever takes longer; in `foreach` the caller's reads. None is left when a read ends.
- A page of over 64 MB of XML, one with a second revision, and stubs are `Damaged`. The limit is there so that a file with all revisions does not fill the memory.
- A failure names the file and the last whole page's id.
- `pages(wanted)` filters by the `PageHead`, before a text is made.
- `textMissing` tells a text that the wiki could not give from an empty page. `bytes` is the wiki's own count, not always the length of the text.

`CheckTexts` (in the tests, run by hand) compares every text of a file with its SHA-1. Run it after a change to the reading; the figures for whole wikis are in [the note](../../docs/research/2026-12-26-dumps-page-text.md).
