# Popular articles: cards Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `--cards {folder}` makes the popular-articles bot write the top 10 as SVG cards in two
looks and two sizes, and a CSV that Google Sheets Sync puts into a Figma template.

**Architecture:** the cards are drawn by our own code: a pure layout over a `Measure` port, with
texts measured by `java.awt.Font` from pinned font files. The inputs (display names from Wikidata,
fonts, logos from Commons) sit behind small ports, so every piece is tested offline.

**Tech Stack:** Scala 3, the JDK's `java.awt.Font` (headless), sttp4, the `ImageInfo` binding
(core) and `WbGetEntities` (ext-wikibase), decline, scalatest.

**Spec:** `docs/superpowers/specs/2026-12-22-popular-cards-design.md`

## Global Constraints

- **Package and folders:** the code lives in `bots/popular` and its package `ua.org.wikimedia.mediawiki4s.bots.popular`; new files go in its sub-package `cards`.
- **Style** follows the bots' rules:
  - direct style on `Wiki[Identity]`;
  - no `F[_]`;
  - bindings, no raw API calls;
  - no `var`, `null`, `return` or tuple accessors;
  - named constants instead of magic numbers;
  - type annotations on public vals;
  - warnings are fatal.
- **Privacy:** no names of people, no local paths and no font or logo files in the repository. The User-Agent is `UserAgent.fromEnv`.
- **Font addresses**, pinned with their SHA-256:
  - `https://raw.githubusercontent.com/JulietaUla/Montserrat/555facfb2a18c72c3c0380f0d9c0f060453a9058/fonts/ttf/Montserrat-Medium.ttf` `dae47428bb041f9716604e0e07b5b0c8585b3bdd8183362f75c69fe7bb3cfaf4`
  - `…/Montserrat-Bold.ttf` `bc6e854971cea46b463be6f9eef4d9cd52f51cfc1fc0dd90c9d3e6483dc0ec61`
  - `…/Montserrat-MediumItalic.ttf` `b544641c1fde7c5228a26ddade08870a9c1dc7426446828fc8aa8acab2521a45`
  - `https://raw.githubusercontent.com/notofonts/notofonts.github.io/949d4047b178e37fe4d09647acaa064fb86bdbcc/fonts/NotoSans/hinted/ttf/NotoSans-Regular.ttf` `478c558ea716033cd60c03438f628dfa75694dcf6b5f6d505a2f05fd2b4f3823`
  - `…/NotoSans-Bold.ttf` `1df075a380fc7cb898acf64c1f7b3b4dd780de3caa860178bf929de35817a913`
  - `…/NotoSans-Italic.ttf` `467e3f89eeca4108bb8710a2b9e0cf2281ac56d5b0609211a83776d0505eecb5`
- **Colours** are the spec's table, verbatim.
- **Sizes:** square 1080×1080, story 1080×1920.
- **Rows on a card:** 10, or fewer when the list is shorter.
- **Output file names:** `blue-square.svg`, `blue-story.svg`, `codex-square.svg`, `codex-story.svg`, `cards.csv`.
- **Layer ids:** `#title`, `#period`, `#footer`, `#rank.{n}`, `#name.{n}`, `#views.{n}`, `#bar.{n}` (n from 1).

## Review Focus

1. **Names that need escaping:** a name with `&`, `<` or `"` (`AT&T`) must give a well-formed SVG and a correctly quoted CSV. Tested in Tasks 3 and 4.
2. **A list shorter than 10 rows, or empty** (a narrow `--min-views`): the cards draw the rows there are; an empty list writes no cards and says so. Tested in Tasks 3 and 7.
3. **A wide first name:** a name longer than the widest bar shrinks, then is cut with `…`, and never leaves its bar. Tested in Task 3.
4. **Fonts or logos that cannot be fetched:**
   - a font whose fetch fails or whose checksum differs stops the cards with a message that names the file, and the list is still written;
   - a missing logo leaves its slot empty, with a note.

   Tested in Tasks 6 and 7.
5. **A period that is not a calendar year:** the footer names both days; Ukrainian months are in the genitive. Tested in Task 1.

---

### Task 1: Card texts (title, period, footer, numbers)

**Files:**
- Create: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/CardText.scala`
- Modify: `bots/popular/src/main/resources/ua/org/wikimedia/mediawiki4s/bots/popular/labels/uk.tsv`
- Test: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/CardTextSpec.scala`

**Interfaces:**
- Produces:
  - `final case class CardText(title: String, period: String, footer: String, locale: java.util.Locale)`, with `def views(n: Long): String`.
  - `object CardText`:
    - `def apply(wiki: String, from: LocalDate, to: LocalDate, texts: Map[String, String]): CardText`;
    - `def forWiki(wiki: String, from: LocalDate, to: LocalDate): CardText`, which reads the texts from `labels/{language}.tsv` through `Labels.read`.

- [ ] **Step 1: Write the failing tests**, in `CardTextSpec`:
  - `forWiki("uk.wikipedia", 2025-01-01, 2025-12-31)` has:
    - title `Найпопулярніші статті української Вікіпедії`;
    - period `2025`;
    - a footer containing `1 січня 2025` and `31 грудня 2025`;
    - `views(765011) == "765\u00a0011"`.
  - From 2025-01-01 to 2025-03-31 the period is `1 січня 2025 — 31 березня 2025`.
  - `forWiki("de.wikipedia", …)`:
    - title `Most read articles of de.wikipedia`;
    - an English footer with `January 1, 2025`, from `DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)` in English;
    - `views(765011) == "765,011"`.
  - A footer key without `{from}` still gives text; nothing fails.
- [ ] **Step 2: Run** `sbt "botsPopular/testOnly *CardTextSpec"`. Expected: it fails to compile.
- [ ] **Step 3: Implement.**
  - Keys in `uk.tsv`:
    - `card.title.wikipedia`: `Найпопулярніші статті української Вікіпедії`;
    - `card.footer`: `Перегляди читачів з {from} до {to}, разом із перенаправленнями, без ботів і краулерів. Джерело: дампи переглядів Вікімедіа (dumps.wikimedia.org).`
  - The English defaults:
    - title `Most read articles of {wiki}`;
    - footer `Readers' views from {from} to {to}, redirects included, bots and crawlers left out. Source: Wikimedia page view dumps (dumps.wikimedia.org).`
  - The title key's project is the part of the wiki's name after the `.`.
  - The locale is `Locale.forLanguageTag(language)`.
  - Days use the pattern `d MMMM yyyy` for a language with texts, and `FormatStyle.LONG` for English.
  - A whole year is 1 January to 31 December of one year.
- [ ] **Step 4: Run** the spec. Expected: it passes.
- [ ] **Step 5: Commit** `Popular cards: the cards' texts`.

### Task 2: Text measure and the SVG writer

**Files:**
- Create in `cards/`:
  - `Measure.scala`: `Face`, `Measure`, `FontMeasure`;
  - `Svg.scala`: elements and escaping.
- Test, in the same test folder:
  - `SvgSpec.scala`;
  - `FontMeasureSpec.scala`.

**Interfaces:**
- Produces:
  - `enum Weight { case Regular, Medium, Bold, Italic }`
  - `final case class Face(family: String, weight: Weight)`
  - `trait Measure { def width(text: String, face: Face, size: Double): Double }`
  - `final class FontMeasure(fonts: Map[Face, Array[Byte]]) extends Measure`. It uses `java.awt.Font.createFont(TRUETYPE_FONT, …)` and `deriveFont` with the size and `TextAttribute.KERNING_ON`. The width is `TextLayout.getAdvance` with `FontRenderContext(null, true, true)`. An unknown face throws `IllegalArgumentException` naming it.
  - `object Svg`:
    - `def escape(text: String): String` replaces `&`, `<`, `>` and `"`;
    - `def document(width: Int, height: Int, body: Vector[String]): String`;
    - `def rect(id: Option[String], x: Double, y: Double, w: Double, h: Double, radius: Double, fill: String, opacity: Double): String`;
    - `def text(id: String, x: Double, y: Double, content: String, face: Face, size: Double, fill: String, anchor: Anchor): String`, where `enum Anchor { case Start, End }`;
    - `def image(id: String, x: Double, y: Double, w: Double, h: Double, png: Array[Byte]): String`, a base64 data URI;
    - `def line(x1: Double, y1: Double, x2: Double, y2: Double, stroke: String, opacity: Double): String`.
  - Numbers in attributes are written with at most 2 decimals, `.` as the separator, whatever the default locale.

- [ ] **Step 1: Write the failing tests.**
  - `SvgSpec`:
    - `escape("AT&T <\"x\">")` gives `AT&amp;T &lt;&quot;x&quot;&gt;`;
    - a document holding every element parses with `javax.xml.parsers.DocumentBuilderFactory`;
    - `text` with `Weight.Bold` writes `font-family="…" font-weight="700"`, and `Italic` writes `font-style="italic"`;
    - under `Locale.setDefault(Locale.forLanguageTag("uk"))`, coordinates still use `.`.
  - `FontMeasureSpec` builds a `FontMeasure` from any TrueType file found under `/usr/share/fonts` and cancels with `assume` when there is none. Checks:
    - `width("ab")` is greater than `width("a")`;
    - the width doubles with the size, within 1%;
    - an unknown face throws.
- [ ] **Step 2: Run** `sbt "botsPopular/testOnly *SvgSpec *FontMeasureSpec"`. Expected: it fails to compile.
- [ ] **Step 3: Implement** as in the interfaces. Font weights in SVG: Regular 400, Medium 500, Bold 700, Italic 400 with italic style.
- [ ] **Step 4: Run** the specs. Expected: they pass, or `FontMeasureSpec` cancels on a host without fonts.
- [ ] **Step 5: Commit** `Popular cards: text measure and SVG writer`.

### Task 3: The card layout and the looks

**Files:**
- Create in `cards/`:
  - `Look.scala`: the two looks and the two shapes;
  - `CardSvg.scala`: the layout.
- Test: `cards/CardSvgSpec.scala`, with `FixedMeasure` in the test sources: `width = text.length * size * 0.6`.

**Interfaces:**
- Consumes: `Measure`, `Face`, `Svg` (Task 2) and `CardText` (Task 1).
- Produces:
  - `final case class CardRow(rank: Int, name: String, views: Long)`
  - `final case class Logo(png: Array[Byte], width: Int, height: Int)`
  - `final case class Card(text: CardText, rows: Vector[CardRow], logos: Vector[Logo])`
  - `enum Shape(val width: Int, val height: Int) { case Square extends Shape(1080, 1080); case Story extends Shape(1080, 1920) }`
  - `final case class Look(name: String, background: String, grid: Boolean, titleFill: String, periodFill: String, barFill: String, barText: String, footerFill: String, footerOpacity: Double, barRadius: Option[Double], uppercase: Boolean, regular: Face, bold: Face, italic: Face, logoFiles: Vector[String])`
    - `barRadius`: `None` means pill ends.
    - `object Look { val Blue: Look; val Codex: Look; val All: Vector[Look] }`, with the spec's colours. `Blue.logoFiles` and `Codex.logoFiles` are the Commons file names of the spec's table, globe first.
  - `object CardSvg`:
    - `def render(card: Card, look: Look, shape: Shape, measure: Measure): String`;
    - `def barArea(shape: Shape): Double`, the widest bar;
    - `def barWidths(rows: Vector[CardRow], area: Double, minimums: Vector[Double]): Vector[Double]`, pure: `max(views ÷ first × area, minimum)`.
  - `val CardRows: Int = 10`

- [ ] **Step 1: Write the failing tests**, in `CardSvgSpec`:
  - `barWidths` of views 1000, 500 and 10 over an area of 700 with minimums 0, 0 and 200 gives 700, 350 and 200.
  - A render of 10 rows parses as XML and holds every layer id of the Global Constraints, `#bar.10` included.
  - A name `AT&T` comes out escaped and parses.
  - A 3-row card has `#bar.3` and no `#bar.4`.
  - A 200-character name ends with `…` and its measured end stays inside `#bar.1`, after reading the `x` and `width` back from the document.
  - The blue look writes `#004aad` and the grid lines; Codex writes `#36c` and `rx="2"`.
  - The square card puts the logos at x beyond `barArea(Square)` plus the margin; the story card puts them under the last bar.
  - The title is uppercase in Blue and as written in Codex.
- [ ] **Step 2: Run** `sbt "botsPopular/testOnly *CardSvgSpec"`. Expected: it fails to compile.
- [ ] **Step 3: Implement the layout.**
  - **Margin:** 64.
  - **Square:**
    - logo column 220 wide;
    - header: the title, wrapped to two lines of the bold face at 38, then the period at 60;
    - rows from y 300; the footer band at the bottom, 110 high;
    - row pitch: the space between them ÷ 10, a bar 80% of it.
  - **Story:**
    - no logo column;
    - the title at 56 and the period at 96;
    - rows from y 420; a logo row 220 high above a footer band 170 high.
  - **Text in a bar:**
    - 42% of the bar's height;
    - the rank and name start-anchored, the views end-anchored at the bar's end minus a padding of half the bar's height;
    - a bar's minimum is the padding, the rank slot (the width of `"10"`), the name, a gap of the text size, the views, and the padding;
    - a name that does not fit the widest bar steps down 5% at a time to 75%, then is cut with `…`.
  - **The footer:** the italic face at 18 (square) or 26 (story), wrapped by measured words.
  - **Logos:** scaled to fit their slot, keeping their aspect.
- [ ] **Step 4: Run** the spec. Expected: it passes.
- [ ] **Step 5: Commit** `Popular cards: layout and looks`.

### Task 4: The CSV for Google Sheets Sync

**Files:**
- Create: `cards/SheetsCsv.scala`
- Test: `cards/SheetsCsvSpec.scala`

**Interfaces:**
- Consumes: `CardRow`, `CardText.views` and `CardSvg.barWidths`.
- Produces: `object SheetsCsv { def render(rows: Vector[CardRow], text: CardText, longest: Int, minimums: Vector[Double]): String }`
  - The header is `rank,name,views,bar`.
  - `bar` is `{round(width)}w`.
  - Lines end in CRLF; a field with `,`, `"`, CR or LF is quoted, with `"` doubled.

- [ ] **Step 1: Write the failing tests:**
  - two rows of 1000 and 500 views with `longest = 600` give `600w` and `300w`;
  - the views are `1\u00a0000` for `uk`;
  - a name `Say "hi", world` comes out as `"Say ""hi"", world"`;
  - the text ends with CRLF.
- [ ] **Step 2: Run** `sbt "botsPopular/testOnly *SheetsCsvSpec"`. Expected: it fails to compile.
- [ ] **Step 3: Implement** as specified.
- [ ] **Step 4: Run** the spec. Expected: it passes.
- [ ] **Step 5: Commit** `Popular cards: CSV for Google Sheets Sync`.

### Task 5: Display names

**Files:**
- Modify: `build.sbt`, so that `botsPopular` also `.dependsOn(extWikibase)`; check the project's name in `build.sbt`.
- Create:
  - `cards/DisplayNames.scala`, with the port, the Wikidata adapter and the override file;
  - `cards/SiteId.scala`.
- Test: `cards/DisplayNamesSpec.scala`

**Interfaces:**
- Produces:
  - `trait NameSource { def labels(titles: Vector[String]): Map[String, String] }`
  - `final class WikidataNames(wikidata: Wiki[Identity], site: String, language: String) extends NameSource`
    - It sends `WbGetEntities(WbGetEntities.labels ++ WbGetEntities.sitelinks, WbGetEntitiesParams().sites(site).titles(chunk*).languages(language).sitefilter(site))`, chunks of `WbGetEntities.MaxIds`.
    - It maps each `Found` entity's `sitelinks.{site}.title` to `labels.{language}.value`.
    - `MissingTitle` and an entity without the label are left out.
  - `object SiteId { def apply(wiki: String): String }`: `uk.wikipedia` gives `ukwiki`, `be-tarask.wikipedia` gives `be_taraskwiki`, `uk.wikisource` gives `ukwikisource`.
  - `object DisplayNames`:
    - `def read(lines: Seq[String]): Map[String, String]`: a title, a tab, a name; `_` read as a space in the title; blank and `#` lines skipped.
    - `def names(titles: Vector[String], source: NameSource, overrides: Map[String, String]): Vector[String]`: the override, else the label, else the title.

- [ ] **Step 1: Write the failing tests**, scripted with `ScriptedBackend.sync` and `Step.api` as in `WikiPageDirectorySpec`:
  - one request:

    ```
    action=wbgetentities
    sites=ukwiki
    titles=Парубій Андрій Володимирович|Україна|Немає
    props=labels|sitelinks
    languages=uk
    sitefilter=ukwiki
    ```

    It answers:
    - one entity with the label «Андрій Парубій»;
    - one without a `uk` label;
    - one `missing` with `site` and `title`.

    Expected: a map with the first title only.
  - `names` gives the override over the label over the title.
  - `SiteId`: the three cases above.
  - `read` skips comments and reads `_`.
- [ ] **Step 2: Run** `sbt "botsPopular/testOnly *DisplayNamesSpec"`. Expected: it fails to compile.
- [ ] **Step 3: Implement** as in the interfaces. Read `labels` and `sitelinks` as the `ujson.Value` the binding gives.
- [ ] **Step 4: Run** the spec. Expected: it passes.
- [ ] **Step 5: Commit** `Popular cards: display names from Wikidata`.

### Task 6: Fonts and logos

**Files:**
- Create:
  - `cards/Fetch.scala`: bytes from an address, with the User-Agent and a size cap;
  - `cards/Fonts.scala`;
  - `cards/Logos.scala`.
- Test:
  - `cards/FontsSpec.scala`;
  - `cards/LogosSpec.scala`.

**Interfaces:**
- Consumes: `Face`, `Weight`, `Look`, `Logo`.
- Produces:
  - `trait Fetch { def bytes(uri: sttp.model.Uri): Array[Byte] }`
  - `final class HttpFetch(backend: Backend[Identity], userAgent: UserAgent) extends Fetch`
    - It does one GET; a status that is not 2xx throws `IOException` naming the address.
    - Bodies are capped at `MaxBytes = 4 * 1024 * 1024`; a longer one throws.
  - `object Fonts`:
    - `final case class Pinned(face: Face, uri: Uri, sha256: String)`;
    - `val All: Vector[Pinned]`, the six of the Global Constraints. The faces are `Face("Montserrat", Medium)` as the Blue look's regular, `Bold`, `Italic` (MediumItalic), and `Face("Noto Sans", Regular)`, `Bold` and `Italic`.
    - `def load(folder: Path, fetch: Fetch): Map[Face, Array[Byte]]`:
      - it reads `{folder}/{file name}` when that file exists and matches the checksum;
      - otherwise it fetches the file, checks it, and writes it through a temporary file and a move;
      - a mismatch throws `IOException("… {file name} does not match its pinned checksum")` and writes nothing.
  - `object Logos`:
    - `def load(commons: Wiki[Identity], files: Vector[String], width: Int, fetch: Fetch): Map[String, Logo]`.
    - It queries `wiki.query.titles(files.map("File:" + _)).prop(ImageInfo(ImageInfo.thumb, ImageInfoParams().urlwidth(width)))`; check the binding's exact form for params.
    - It fetches each `thumburl` and keys the result by file name.
    - A file without a thumb, or a fetch that fails, is left out.

- [ ] **Step 1: Write the failing tests.**
  - `FontsSpec`, with a fake `Fetch` that counts calls and a temporary folder:
    - bytes whose hash differs throw, and the folder stays empty;
    - with `All` replaced by one entry whose checksum is that of the fake's bytes, a second `load` does not fetch again.
    - `load` takes the pinned list as a parameter so the test can pass its own: `def load(folder: Path, fetch: Fetch, pinned: Vector[Pinned]): Map[Face, Array[Byte]]`, with `load(folder, fetch)` using `All`.
  - `LogosSpec`, scripted:
    - one `prop=imageinfo` request with `iiprop=url` (or whatever the thumb selection sends; read it from `ImageInfo.thumb`), `iiurlwidth=440` and two titles;
    - one answer with a `thumburl` and one page `missing`;
    - expected: one logo of the fake's bytes and the thumb's size.
- [ ] **Step 2: Run** `sbt "botsPopular/testOnly *FontsSpec *LogosSpec"`. Expected: it fails to compile.
- [ ] **Step 3: Implement** as in the interfaces.
- [ ] **Step 4: Run** the specs. Expected: they pass.
- [ ] **Step 5: Commit** `Popular cards: pinned fonts and logos from Commons`.

### Task 7: Options, wiring and docs

**Files:**
- Modify:
  - `Options.scala`: add `cards: Option[Path]`, `names: Option[Path]` and `barWidth: Option[Int]`;
  - `Main.scala`;
  - `bots/popular/README.md`;
  - `CLAUDE.md`, the botsPopular entry.
- Create: `cards/Cards.scala`, which writes the files.
- Test:
  - `OptionsSpec.scala`;
  - `cards/CardsSpec.scala`.

**Interfaces:**
- Consumes: everything above.
- Produces: `object Cards { def write(folder: Path, report: Report, names: Vector[String], text: CardText, logos: Map[String, Logo], fonts: Map[Face, Array[Byte]], barWidth: Option[Int]): Vector[Path] }`
  - It writes the four SVGs and `cards.csv`, each through a temporary file and a move, and returns their paths.
  - `names` lines up with the report's first `CardRows` rows.
  - An empty report writes nothing and returns an empty vector.

- [ ] **Step 1: Write the failing tests.**
  - `OptionsSpec`:
    - `--cards out --names n.tsv --bar-width 600` parses;
    - `--bar-width 0` is refused with `--bar-width is at least 1`;
    - `--names` without `--cards` is refused with `--names and --bar-width need --cards`.
  - `CardsSpec`:
    - `write` in a temporary folder makes the five files;
    - each SVG parses;
    - the CSV has 1 + min(10, rows) lines;
    - an empty report writes none.

    The fonts come from a system TTF mapped to all six faces; cancel with `assume` when there is none, as in Task 2.
- [ ] **Step 2: Run** `sbt "botsPopular/testOnly *OptionsSpec *CardsSpec"`. Expected: it fails.
- [ ] **Step 3: Implement.**
  - **In `Main`, with `--cards`:**
    1. Load the fonts from `{cache}/fonts`.
    2. Load the logos of every look from a `Wiki` of `commons.wikimedia.org`, at twice the logo slot's width; 440 is enough for both shapes.
    3. Take the names from `WikidataNames` on a `Wiki` of `www.wikidata.org`, with `SiteId(options.wiki)` and the wiki's language, and the overrides from `--names`.
    4. Write the cards and print one line per file to the standard error.
  - **The list comes first:** it is written before the cards. A failure of the cards is reported (`cards not written: …`) with exit status `Failed`, the list already out.
  - **The README:**
    - a "Cards" section with the options and the files;
    - the Google Sheets Sync steps: import the SVG into Figma, restyle it, then sync the sheet made from `cards.csv`;
    - a note that whether Figma keeps the layer ids is not yet checked.
  - **`CLAUDE.md`:** one sentence on `--cards` in the botsPopular entry.
- [ ] **Step 4: Run** `sbt botsPopular/test "botsPopular/scalafixAll --check" scalafmtCheckAll`. Expected: everything passes.
- [ ] **Step 5: Check by hand.**
  1. Run the bot for 2025 with `--cards` into the scratchpad.
  2. Render each SVG with headless Chrome (`google-chrome --headless --screenshot`).
  3. Look at the four images: no text outside its bar, logos placed, period `2025`.
- [ ] **Step 6: Commit** `Popular cards: --cards writes SVG cards and the Sheets CSV`.
