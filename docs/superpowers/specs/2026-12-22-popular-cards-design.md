# Popular articles: cards for the blog and social media

## Intent

Each January Wikimedia Ukraine posts the year's most read articles of the Ukrainian Wikipedia on
its blog ([2025](http://blog.wikimedia.org.ua/2026/01/13/most-popular-2025/)) and on its social
media (the [Telegram post of 2025](https://t.me/wikimedia_ua/2232)), with images of the top 10 made
in Figma by hand. The popular-articles bot ([its design](2026-12-21-popular-articles-design.md))
gives the list; this change gives the images too: SVG cards drawn by the bot, and a spreadsheet that
fills a designer's own Figma template.

## What the past posts show (read 2026-12-22)

- **Every January since 2018:** a numbered top 50 of links on the blog, «Назва — 765 011
  переглядів»; since 2024 four cards: the top 10 and three themes (2025: «Сили оборони», «Кіно і
  серіали», «Померли у 2025»).
- **The cards:** Wikimedia Ukraine's blue (`#004aad`) with a faint grid, a white bold uppercase
  title, white rounded bars whose length follows the views, a dark rank, name and views inside each
  bar, the Wikipedia globe and the Wikimedia Ukraine logo, a footer on the method. Square on the
  blog (940×788 in 2025, 999×999 in 2024); tall, story-shaped images on Telegram.
- **Names, not titles:** «Андрій Парубій» for the article «Парубій Андрій Володимирович».
- **Errors a generated card avoids:** the 2025 cards' footer gives 2024 as the period; the 2024
  cards have an axis whose equal steps read 0, 300 000, 500 000, 1 000 000, and «НАПОПУЛЯРНІШІ».
- **The published count is all traffic** (crawlers included, with redirects): 765,011 for «Україна»
  in 2025, where the REST API's `all-agents` gives 755,541 for the title and `user` 655,718. The
  cards say which count they show.

## Approaches

- **The Chart extension** ([Extension:Chart](https://www.mediawiki.org/wiki/Extension:Chart), on
  uk.wikipedia and Commons): vertical bars only, one fixed palette, no labels on bars, no fonts or
  logos, data on Commons. Right for a chart on a wiki page, not for a branded card. Its renderer
  ([chart-renderer](https://gitlab.wikimedia.org/repos/mediawiki/services/chart-renderer), Apache
  ECharts on Node) would bring Node into the build for the same limits.
- **A JVM charting or SVG library** (JFreeChart, XChart, JFreeSVG, Batik): axes and legends we do
  not want, and SVG drawn through `Graphics2D` as flat, generically named paths, poor layers in
  Figma.
- **A Figma plugin of our own with a JSON format of ours:** not needed: the free
  [Google Sheets Sync](https://docs.sheetssync.app/special-data-types.md) sets a layer's text,
  colour, visibility and width (`612w`) from a sheet's cells.
- **Chosen:** the bot writes the SVG itself (a background, texts, rounded rectangles and two images;
  no library), measuring text with the JDK's `java.awt.Font`, and a CSV in the shape Google Sheets
  Sync reads.
- **Amended (owner's request, after the branch review):** the SVG's XML is written through the
  JDK's StAX writer (`javax.xml.stream.XMLStreamWriter`), which escapes every value and declares the
  namespaces, rather than as strings; the characters XML 1.0 forbids, which StAX writes as they are,
  are dropped first. Compared with it: Scalatags (typed SVG names, a dependency last released in
  April 2024), scala-xml (verbose without XML literals, which Scala 3 means to drop), the JDK's DOM
  with a `Transformer` (a whole tree for no gain) and JFreeSVG or Batik (Java2D drawing, no named
  layers).

## The design

### Outputs

`--cards {folder}` writes, beside the list (which still goes to the standard output or `--out`):

- `blue-square.svg`, `blue-story.svg`, `codex-square.svg`, `codex-story.svg`: the top 10 in two
  looks and two sizes;
- `cards.csv`: one row per article of the cards, for Google Sheets Sync.

Each SVG names its layers as Google Sheets Sync does (`#rank.1`, `#name.1`, `#views.1`, `#bar.1`,
and `#title`, `#period`, `#footer`), so an SVG imported into Figma is already a template the CSV
fills. Whether Figma keeps an SVG `id` as the layer name is checked by hand in Figma before the pull
request is reported done; the README says what was found.

### Sizes

- **Square:** 1080×1080, the logos in a column on the right of the bars.
- **Story:** 1080×1920, larger rows, the logos side by side under the bars.

### Looks

| | Blue (Wikimedia Ukraine) | Codex |
|---|---|---|
| Background | `#004aad`, a grid of white lines at 6% | `#fff` (`background-color-base`) |
| Title, period | white, bold, uppercase | `#202122` (`color-base`); period `#36c` (`color-progressive`) |
| Bars | `#fff`, pill ends | `#36c` (`background-color-progressive`), 2 px corners (`border-radius-base`) |
| Text in bars | `#101418` | `#fff` (`color-inverted`) |
| Footer | white at 75% | `#54595d` (`color-subtle`) |
| Typeface | Montserrat (Medium, Bold) | Noto Sans (Regular, Bold), standing for Codex's system stack |
| Logos | `Wikipedia-logo-v2.svg` (the globe), `Wikimedia Ukraine logo horiz W.svg` (white) | `Wikipedia-logo-v2-uk.svg` (globe and wordmark), `Wikimedia Ukraine logo horiz pms.svg` (colour) |

The Codex colours are the tokens of
[`@wikimedia/codex-design-tokens`](https://www.npmjs.com/package/@wikimedia/codex-design-tokens)
2.9.0; the blue was sampled from the 2025 cards. The looks are constants in the code, one value
each.

### Layout

- **Bars:** the first fills the bar area; each other is `views ÷ first` of it, but never shorter
  than its own text (padding, rank, name, views), as the published cards do.
- **A name too long for the widest bar** is drawn smaller, down to 75% of the row's size, then cut
  with `…`.
- **The footer** wraps to the card's width by measured text.
- **Text is measured** with the typeface's own font files (`java.awt.Font`, kerning on), so the
  layout matches what Figma or a browser draws with that typeface; the SVG names the family and
  weight. The fonts are not embedded: Figma has every Google font; a browser without them falls back.

### Texts

- **Title:** `popular-card-title-wikipedia`, or `popular-card-title` for another project, in the wiki's
  language (`i18n/uk.json`: «Найпопулярніші статті української Вікіпедії»; English: «Most read articles
  of $1»).
- **Period:** the year for a whole calendar year (`2025`), else both days in the wiki's language
  (`1 січня 2025 — 31 березня 2025`, `java.time` with the language's locale).
- **Views:** grouped by the language's locale (`765 011`, a no-break space for Ukrainian).
- **Footer:** `popular-card-footer` with the first and the last day: the count shown (readers' views, redirects
  included, crawlers left out), the period's days and the source (the Wikimedia page-view dumps).

### Display names

- **By default** the label of the article's Wikidata item in the wiki's language (`WbGetEntities`
  with `sites={dbname}`, `titles`, `props=labels|sitelinks`, `languages`, `sitefilter`; the dbname
  is the language with `-` as `_`, then `wiki` for Wikipedia or the project's name), 50 titles to a
  request; the title itself when the article has no item or no label.
- **`--names {file}`:** a title, a tab, the name; it wins over Wikidata.

### Fonts and logos

- **Fonts:** fetched once from pinned addresses (Montserrat from
  [its repository](https://github.com/JulietaUla/Montserrat), Noto Sans from
  [notofonts](https://github.com/notofonts/notofonts.github.io), both OFL), checked against a
  SHA-256 kept in the code, and kept in `{cache}/fonts/`; a file that does not match is refused.
- **Logos:** from Commons at run time through the `ImageInfo` binding (`thumb` at twice the drawn
  width), downloaded and embedded as PNG data. Nothing of either is kept in the repository.

### The CSV

The columns are `rank`, `name`, `views` and `bar`:

- `views` is formatted as on the card;
- `bar` is a width in Google Sheets Sync's form (`612w`) for a longest bar of `--bar-width`
  pixels (default: the square card's).

The file is RFC 4180, UTF-8.

## Not now

- **Themed lists** (by category): a follow-up; the cards take one list.
- **PNG:** exported from Figma or a browser; the bot does not raster.
- **A Figma plugin of our own.**
- **Card text for languages other than Ukrainian:** the English defaults stand.

## Testing

- **Layout** against a fake measure (a fixed advance per character):
  - bar lengths and the shortest bar;
  - the shrinking and the `…`;
  - footer wrapping;
  - escaping of `&` and `<`;
  - the layer ids.
- **Every card** parses as XML.
- **The CSV:** quoting, widths, number format.
- **Period and footer texts:** a year, a range, Ukrainian and English.
- **Display names**, scripted with `ScriptedBackend`: a label, an item without the label, a title
  without an item, the file winning.
- **Fonts:** a checksum mismatch refused, a cached file not fetched again.
- **Options:** `--cards`, `--names`, `--bar-width`.
- **By hand:** the 2025 cards, read in a browser.
