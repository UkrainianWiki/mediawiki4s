# Page text of whole wikis: is every page read, and how fast

Measured on 2026-12-26 with `CheckTexts` of `dumps/pages` (test sources), which folds a file on 8 threads and compares every text with the
SHA-1 and the length that the file gives it. The files are Wikimedia's
[content file exports](https://dumps.wikimedia.org/other/mediawiki_content_current/) of 2026-12-01; the Ukrainian Wikinews has none, so its
[`pages-articles` dump](https://dumps.wikimedia.org/ukwikinews/) of the same day was read, which has no talk or user pages.

OpenJDK 21.0.13, commons-compress 1.28.0, 12 logical processors, `-Xmx2g`.

## Every page

The number of pages is that of the `<page>` lines which `bzcat | grep -c` counts, in every file.

| Files | Pages | SHA-1 fits | Another SHA-1 | No SHA-1, all empty | Not given by the wiki |
| --- | ---: | ---: | ---: | ---: | ---: |
| Ukrainian Wikipedia, both files | 5,413,891 | 5,408,956 | 10 | 4,924 | 1 |
| Ukrainian Wikisource | 590,116 | 574,679 | 0 | 15,437 | 0 |
| Ukrainian Wiktionary | 81,584 | 81,487 | 1 | 96 | 0 |
| Crimean Tatar Wikipedia | 59,281 | 59,222 | 0 | 59 | 0 |
| Ukrainian Wikiquote | 42,785 | 42,667 | 0 | 118 | 0 |
| Wikimedia Ukraine | 10,011 | 9,929 | 0 | 82 | 0 |
| Ukrainian Wikinews | 6,646 | 6,641 | 5 | 0 | 0 |
| Ukrainian Wikibooks | 3,791 | 3,754 | 0 | 37 | 0 |
| Ukrainian Wikivoyage | 3,598 | 3,547 | 0 | 51 | 0 |
| Commons, one file of 402 MB | 224,719 | 428,944 | 0 | 7 | 0 |

- **Through `PageDumps`** (the same day, by hand): the newest run of the Ukrainian Wikivoyage, 4,959,813 bytes, gave 3,598 pages
  streamed, downloaded into a folder and read from that folder with `verify`; the Ukrainian Wikipedia's two files, read as one run from a
  folder by `fold` on 4 threads, 5,413,891, as above.
- **The 16 texts with another SHA-1 are the files' own.** Cut out of `bzcat`'s output without an XML parser and given to `sha1sum`, each has a
  SHA-1 other than the file says, the one the library found, while its neighbours' fit.
- **On Commons** 204,232 pages have a second text, their structured data (`mediainfo`); the texts of both kinds are counted.
- **One page of the Ukrainian Wikipedia** has a length and a SHA-1 but no text: `textMissing`. No hidden text was met.
- **Another length is no damage.** The SHA-1 fits, but `bytes` counts otherwise, in all 5,248 `proofread-index` and 144,208 of the 159,521
  `proofread-page` texts of Wikisource, in every `wikibase-mediainfo`, and in a few `wikitext` pages.

## How fast

The goal was the Ukrainian Wikipedia (3.16 GB packed) in at most 4 minutes on 8 threads of an idle machine. The machine was not idle: the load
is the one-minute average before each of the two files, the second one's holding this program's own part. The times include the SHA-1 checks.

| Run | Load | First file | Second file | Both | CPU, both |
| --- | --- | ---: | ---: | ---: | ---: |
| 1 | 9 and 16 | 138.4 s | 90.3 s | **228.7 s** | 1,613 s |
| 2 | 16 and 16 | 148.1 s | 91.4 s | **239.5 s** | 1,665 s |
| 3 | 19 and 20 | 156.9 s | 88.9 s | **245.8 s** | 1,652 s |

So twice within the goal, and 6 s over it at the highest load. Where the CPU time of the three runs went:

| | Seconds | Share |
| --- | ---: | ---: |
| Unpacking, with garbage collection and the compiler | 1,262 to 1,293 | 77 to 78% |
| Reading the XML and checking the texts | 334 to 358 | 21 to 22% |
| The caller's thread: reading the file, finding blocks, cutting and joining | 18 | 1% |

- **The caller's thread holds nothing up:** it is busy for 18 of about 240 seconds.
- **The XML must be read on the threads too:** with the checks it is over 5 minutes of work, more on one
  thread than all of it takes now.
- **Commons is slow for its size:** the file of 402 MB took 151 s and 877 s of CPU time (load 7), since its text packs much better: the
  first 40 MB of another file of Commons unpack to 26 times their size, the Wikipedia's second file to 7 times its own.

## Memory

The whole Ukrainian Wikisource was read on 8 threads with `-Xmx128m` as fast as with `-Xmx256m` (17 s at a load of 13), and on one thread with
`-Xmx64m` (77 s at a load of 14). With `-Xmx2g` the parts of the heap grew to at most 1.3 GB together, nearly all of it garbage not collected
yet; that was the first file of the Ukrainian Wikipedia, in the second of its three runs.
