# Works of four Wikisources, ours and MediaWiki's

Measured on 2027-01-02, for the last step of the [plan for `<pages>`](../superpowers/plans/2027-01-01-wikisource-pages.md): does our renderer give real works as MediaWiki does, with their scans, headers and style sheets?

## How

- **The works:** 100 pages by chance from each of four Wikisources, of the pages of the main namespace that have `<pages` in their own text, by the [dumps](https://dumps.wikimedia.org/) of 1 December 2026: 139,766 such pages in Ukrainian, 3,008 in Hebrew, 531,424 in French and 379,093 in English.
  Half of the 100 show two scans or fewer in French and English, and one in Hebrew and Ukrainian, where dictionaries have a page for each word; the most are 440.
- **The judge** is MediaWiki 1.47.1 with ProofreadPage at `806cb9b3`, set up as each wiki by what it tells of itself (namespaces, messages, limits), with the texts of pages, templates and modules from the dumps, and the facts of files and items from the API. It has no network.
- **Ours** was given the same. The HTML of both is compared to the byte.
- **Whether a reader sees what the judge gives** was asked of the wikis themselves: ten pages of each by `action=parse` (the classic parser), and the same ten by our `LiveWiki`.

## What came out

| Wiki | Same to the byte | Same as read | Different | Why not the same |
| --- | --- | --- | --- | --- |
| Ukrainian | 97 | 0 | 3 | 2 a page of a book as a picture, 1 MediaWiki's own marks |
| Hebrew | 99 | 0 | 1 | a page of a book as a picture |
| French | 99 | 0 | 1 | notes (`<score>`) |
| English | 98 | 1 | 1 | MediaWiki's own marks; a sound |
| **All** | **393 (98.3%)** | **1 (0.3%)** | **6 (1.5%)** | 5 (1.3%) are known gaps, each told as a problem; 2 (0.5%) are faults of MediaWiki |

MediaWiki's own marks (`UNIQ…QINU`) are left in its page where a template with a style sheet stands in a link; the live wikis show them too.

Before this comparison it was 97, 99, 7 and 84, for two reasons that no made-up case had shown:

- **The French header asks how large the scan file is** (`mw.title.new(…).file.width`), on 92 of 100 pages. For a file with pages we refused every such question, as the API does not tell the size of each page. It does tell that of the first, which is what `width` is.
- **The style sheet of a volume is often a redirect** to that of the first volume, on 14 of 100 English pages. `<templatestyles>` follows none, but `<pages>` does.

A third thing was seen on one French page: a work without a field for its table of contents has its chapters from all fields, and one of them called a library that we do not have (`mw.ext.proofreadPage`, in a count of proofread scans). The whole tag stayed as it was written; now only that call does, and the page is the same as the judge's.

**The live wikis agree with the judge.** 38 of the 40 pages are the same by `LiveWiki` and by the wiki, and the other 2 have a book as a picture. Two things are left out, which Wikimedia's wikis add to pictures and 1.47.1 does not: `?utm_source=…` in addresses and `data-file-width`.

## Footnotes over two scans

A note that goes on in the next scan (`<ref follow=…>`) is rare among all works: 2 of the 400 have one. So 30 more works with one were drawn from each wiki (of 130 in Ukrainian, 14,316 in French and 6,360 in English, among those whose tag has numbers; Hebrew has 2). Of these 92 works 88 are the same to the byte, one is the same as read (MediaWiki's own marks again), and three Ukrainian ones have a book as a picture. No note is joined otherwise than MediaWiki joins it.

## Long works

The three works with most scans of each wiki, and three of 50 scans each (Hebrew has none of 50): 17 of 21 are the same to the byte, and 4 have a book as a picture. Measured on a desktop computer that had other work to do, with everything that is asked for in memory, after ten renderings:

| Work | Time | Memory that one rendering uses up | What is held after it | HTML |
| --- | --- | --- | --- | --- |
| 50 scans (nine works) | 50–230 ms | 13–98 MB | under 2 MB | 80–520 KB |
| 451 scans (longest Ukrainian) | 262 ms | 122 MB | 2 MB | 830 KB |
| 1,066 scans (longest English) | 348 ms | 168 MB | 1 MB | 740 KB |
| 2,283 scans (longest of all, French) | 766 ms | 359 MB | 4 MB | 1.4 MB |

## Requests

`LiveWiki` needs 5 to 8 requests for a page in Hebrew, 7 to 20 in Ukrainian, 10 to 27 in English and 9 to 37 in French, one after another, after 11 for the site. Most are for templates and links, and for Wikidata's items that the header asks for.

## What is left

- **A page of a book as a picture** (`[[File:….djvu|page=5]]`), as on title pages: 3 of 400 pages, 2 of 100 in Ukrainian. The size and the address of such a picture are decided by the extensions for DjVu and PDF. It is told as `NoFile`.
- **Sounds** (1 of 400) and **notes** (`<score>`, 1 of 400), told as `NoFile` and `NoTag`.
- **The library `mw.ext.proofreadPage`** (1 of 400, where it changes nothing now), told as `NoLuaLibrary`.

These shares are from 100 pages a wiki: what none of 100 has, 3% of its works may still have.
