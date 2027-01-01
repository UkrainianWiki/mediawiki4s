# Wikisource: sections and scanned pages: design

`<pages>` shows the scans of a work as one text, and is on 95% of the French Wikisource's pages (533,506); `<section>` is on 63% there, `{{#lst:}}` on 50% of the Hebrew one's ([the gaps](../../parser-features.md#gaps)). Without them a Wikisource renders as nothing.

Two extensions have them: [LabeledSectionTransclusion](https://github.com/wikimedia/mediawiki-extensions-LabeledSectionTransclusion) (about 470 lines) and [ProofreadPage](https://github.com/wikimedia/mediawiki-extensions-ProofreadPage) (of which the tags are about 900 lines). Both were read at their branch `REL1_47`.

## Part 1: sections

`<section begin="a"/> … <section end="a"/>` marks a part of a page and shows nothing. Its name in the wiki's language counts too: `<abschnitt>` and `<קטע>`, with their own `begin` and `end`.

- `{{#lst:page|a|b}}` puts in the parts from `a` to `b`, all of them, of the page as it is transcluded; an empty `a` begins at the page's top. `{{#lstx:page|a|text}}` puts in all the rest, with `text` in place of the part. `{{#lsth:page|heading|to}}` puts in a section by its heading. Their other names (`#section`, `#section-x`, `#section-h`) come from the wiki's words.
- **Where it stands:** the functions in `wikitext-expand`, as they are functions of templates; the tag in `wikitext-html`, by the interface of extensions. The parser knows `<section>` already.
- **Odd, and kept:** the tag is looked for only at the top of the page's tree, not in a call. `#lsth` reads the heading by a pattern on the page's source and not by the parser. A name longer than 2,048 bytes gives nothing. A page that is missing is a link to it.

It is used on Wikipedias too: 1.6% of the English one's pages have `#lst`, 1.2% of the Chinese one's.

## Part 2: `<pages>`

```
<pages index="Example.djvu" from=5 to=9 fromsection="a" tosection="b" header=1 />
```

It makes wikitext, which is then expanded: for each page a number by the wiki's template `MediaWiki:Proofreadpage_pagenum_template`, and the page by `{{:Page:Example.djvu/5}}` or `{{#lst:…}}`. So it needs part 1.

**What only the wiki knows** is asked of `PageSource`, one question for a whole work:

```scala
/** The scans of a work, in their order. */
def scans(@unused index: PageTitle): Option[ScansOf] = None

final case class Scan(title: PageTitle, number: String)
final case class ScansOf(scans: Vector[Scan], isFile: Boolean)
```

`number` is the one printed on the page, as the index's `<pagelist>` gives it (`iv`, `12`, `12<sup>r</sup>`). How far a page is proofread stands in its own text (`<pagequality level="3" …/>`), which is asked for anyway; a page without text (level 0) gets no number. `LiveWiki` fills it by `list=proofreadpagesinindex`, whose binding `ext-wikisource` has. Without an answer the tag stays as it is written, with a problem.

**The header.** Of 80,285 `<pages>` in the first part of the French Wikisource's dump about 69,000 have `header=`, so it is no corner case. It calls `MediaWiki:Proofreadpage_header_template` with the fields of the index page and with the chapter before and after, which are read from the links in the index's table of contents. The fields are in the index page's own text, and which there are in the wiki's page `MediaWiki:Proofreadpage_index_data_config.json`. Both are pages, so `PageSource.pages` gives them.

| Attribute | In those 80,285 tags |
|---|---|
| `from`, `to` | about 72,400 and 72,600 |
| `header` | 69,400 |
| `fromsection`, `tosection` | 46,200 and 45,800 |
| `prev`, `next`, `current` | 37,300, 37,200 and 8,800 |
| `onlysection`, `include`, `exclude`, `step` | 1,100, 330, 310 and 130 |

(Counted on 2027-01-01 over what 75 seconds read of the dump of 20261201; `onlysection` and the like are searched as words in the tag's line, so the numbers are near and not exact.)

**Errors** are the extension's seven messages for this tag, in the wiki's language, by `ExpansionSite.messages`.

## Part 3: a scanned page and its index

A page `Page:…` is wikitext with a header and a footer in `<noinclude>` and a tag `<pagequality level="3" user="…" />`; an `Index:` page is a form whose fields go through a template. Nobody reads these as works, and they are not in our counts. Left out for now; `<pagelist>` stays as it is written, with its problem. **The tag `<pagequality>` names an account**, so no such page goes into our cases but a made-up one.

## Approaches to `<pages>`

1. *Make the wikitext that the extension makes, and expand it* (recommended). The bytes agree for free, and the templates of a wiki work.
2. *Ask the wiki for the HTML of each scan.* Quick for a server, but it needs the wiki, and sections and footnotes go over several scans.

**Module:** functions in `expand`, the tags in `wikitext-html` as two extensions. No new artifact: no library is needed, and it should be about 100 KB.

## How it is checked

- **The judge** gets both extensions at `REL1_47` in a flag each (`"sections":true`, `"scans":true`), cloned once into the cache as Kartographer is. It has no scanned file: a small double of the file's handler tells the number of pages, as the truth script already does for pictures.
- Cases for each attribute, each error and each way to write a range; the extensions' own parser tests in `SuiteFiles`.
- **Real works:** 100 drawn at random from each of the French, Ukrainian, Hebrew and English Wikisource, with their templates from the dumps. The bar is that of the other steps: each difference is read and has a reason.

## Steps, each a pull request

1. `#lst`, `#lstx`, `#lsth` and `<section>`.
2. `<pages>` with ranges, sections and numbers; `PageSource.scans`; `LiveWiki`.
3. The header with the index's fields; the real works and the note; the comparison's page made again.

Footnotes that go over two scans (`<ref follow="…">`) are Cite's own; step 3's works will show whether ours hold.

## Decided by the owner (2027-01-01)

Part 3 is left out.
