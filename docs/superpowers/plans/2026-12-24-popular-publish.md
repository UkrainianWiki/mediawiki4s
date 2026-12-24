# Popular bot: publishing from the command line. Implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task by task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The popular bot's command line can publish the list to a page of the wiki it counted and
upload the cards to Commons. Without `--confirm` it is a dry run that shows what would be sent;
with `--confirm` it sends the writes.

**Architecture:** Publishing is a new engine step behind a port, `Publishing`, in the same way
counting is behind `Sources`:
- the engine decides what to publish and tells it;
- `LivePublishing` writes through the library's `wiki.pages.edit` and `wiki.pages.upload`;
- the engine specs use a fake.

The cards that go to Commons are drawn with their text as glyph outlines read from the pinned
fonts. The glyph positions come from the same layout code the measurer uses, so the outlined cards
are laid out exactly as the cards written to the folder, which keep their text as text.

**Tech Stack:** Scala 3.9, decline, Apache FontBox (already a dependency of the engine), the
library's `PageOps`, `Upload` and `Sites`, scalatest with `ScriptedBackend`.

**Spec:** `docs/superpowers/specs/2026-12-22-popular-desktop-design.md`, section "3. Publishing
from the command line". It is approved. It builds on `docs/superpowers/specs/2026-12-22-popular-ui-design.md`.

## Global Constraints

- The markers are exactly `<!-- mediawiki4s-popular -->` and `<!-- /mediawiki4s-popular -->`.
  An existing page changes only between them. A page without them is refused. A new page is
  created with `createonly`.
- The list that is published is the wikitable that `Render.list` writes (`Format.Wiki`), whatever
  `--format` says.
- The save is guarded by the revision it read (`wiki.pages.edit`). Its summary names the bot and
  the period.
- Each card file is named `{prefix} {look} {shape} {period}.svg`. The prefix is an option whose
  default comes from the labels file.
- Each description page holds `{{Information}}` (the description in the wiki's language from the
  labels file, the date, the source naming the bot and the list's page, the author the account),
  then the licence (`--card-licence`, default `Cc-by-sa-4.0`), then the trademark template for the
  Wikimedia logos with each logo file credited, then a category (`--card-category`).
- An existing file is refused unless `--replace-cards`, which uploads a new version. The wiki's
  upload warnings stop the upload and are shown.
- The published cards hold their text as outlines. The cards written to the folder keep their text
  as text, and their bytes do not change.
- Without `--confirm` a publication is a dry run: the diff of the page, and each file's name and
  description page, are printed, and nothing is sent (`WikiConfig.dryRun`). With `--confirm` the
  writes go out, paced by the library.
- The login is from `Credentials.fromEnv` through `Sites.open`: one login for the wiki and one for
  `commons.wikimedia.org`.
- The bot is no longer read-only. CLAUDE.md's entry and the bot's README say what it writes and
  when.
- `java.desktop` stays out of the engine's main code: FontBox's `getPath` returns an AWT
  `GeneralPath`, so outlines are built from `GlyphDescription` (points, flags, contour ends).
- House rules apply: direct style (no `F[_]` in bots); bindings, not raw calls; no tuple
  accessors; named constants; fatal warnings; scalafmt; `scalafixAll --check`; neutral test data;
  no test writes to a real wiki.

## Review Focus

1. **A page with the markers twice, the closing one first, or only one of them.** The page is
   refused and nothing is saved. Tests are in Task 3.
2. **A page edited by someone between the read and the save.** The library merges or retries, and
   the list must still land between the markers, with the text around them kept. The retry
   re-applies the transform; a test is in Task 6.
3. **Credentials that lack a right** (no `upload` with `--publish-cards`, no `reupload` with
   `--replace-cards`, no `createpage` for a new page). The run is refused right after the login,
   before anything is counted, so nothing is saved halfway. Tests are in Task 6.
4. **A prefix or labels text that makes a file name Commons refuses** (`#<>[]|{}/:\`, a control
   character, more than 240 bytes). It is refused when the options are checked, before the count.
   Tests are in Tasks 3 and 4.
5. **A character the font lacks** (an emoji in a `card_name`) under outlines. It is drawn with the
   glyph the measurer advanced by (`.notdef`, or the substitute space or hyphen), so the layout
   matches the measured width. A test is in Task 1.

---

### Task 1: Glyph layout and outlines

**Files:**
- Modify: `bots/popular/core/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/Measure.scala`
- Create: `bots/popular/core/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/Outline.scala`
- Test: `bots/popular/core/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cards/OutlineSpec.scala`

**Interfaces:**
- Produces:
  - `final case class PlacedGlyph(glyph: Int, x: Double)`;
  - `FontMetrics.layout(text: String, size: Double): Vector[PlacedGlyph]` together with
    `FontMetrics.width`;
  - `trait Glyphs extends Measure { def outline(text: String, face: Face, size: Double, x: Double, baseline: Double): String }`,
    which gives SVG path data in absolute coordinates, `""` for a text with nothing to draw;
  - `final class FontGlyphs(fonts: Map[Face, Array[Byte]]) extends Glyphs`, whose `width` is
    `FontMeasure`'s.

- [ ] **Step 1: Write the failing tests** in `OutlineSpec`, on the fonts of `TestFonts`:
  - "lays glyphs out where the width ends": for every text of `KerningCorpus` and each face at
    sizes 12, 37.5 and 64, the last glyph's `x` plus its advance equals
    `FontMeasure.width(text, face, size)` to the last bit (`==` on `Double`);
  - "draws a letter as closed contours": `FontGlyphs.outline("I", Montserrat Bold, 100, 0, 0)`
    matches `^M[^M]*Z(M[^M]*Z)*$`. Its every coordinate pair lies within the glyph's bounding box
    from the `glyf` table, scaled by 100/unitsPerEm and with y flipped;
  - "places the second glyph at its layout x": for "II", the second contour's points are the
    first's moved by `layout(...)(1).x`, within 1e-9;
  - "draws a missing character as the glyph it was measured with": an emoji gives the contours of
    glyph 0, or none when glyph 0 is empty, at the place the layout gives it; U+2009 in a font that
    lacks it gives no contour and advances by the space's width;
  - "draws nothing for nothing": `outline("", …)` is `""`, and so is a text of spaces only.
- [ ] **Step 2: Run** `botsPopular/testOnly *OutlineSpec`.
  Expected: it does not compile, because `layout` and `FontGlyphs` do not exist.
- [ ] **Step 3: Implement.**
  - Fold `width`'s loop into `layout`, which keeps each glyph's position: the run's start plus the
    in-run position, summed as `Float`s exactly as now.
  - Define `width` as the end of `layout`, so `width` stays bit for bit what it was.
    `FontMeasureSpec` must still pass unchanged.
  - Build the outline from FontBox's `GlyphTable.getGlyph(id).getDescription`:
    - walk each contour (`getEndPtOfContours`), with on-curve points from `getFlags & ON_CURVE`;
    - between two off-curve points, insert the implied on-curve midpoint;
    - start a contour that begins off-curve at the midpoint, or at its last point if that one is on
      curve;
    - write `M`, `L` and `Q`, and end each contour with `Z`;
    - give numbers through `Svg.number`;
    - scale by `size / unitsPerEm`, with y flipped about the baseline.
  - Composite glyphs come resolved through `GlyfCompositeDescript`'s points.
  - Glyphs `Kerning.Ignorable` and `Kerning.Invisible` draw nothing.
- [ ] **Step 4: Run** `botsPopular/testOnly *OutlineSpec *FontMeasureSpec *CardSvgSpec`.
  Expected: PASS.
- [ ] **Step 5: Commit** with the message `Popular cards: glyph layout and outlines from the pinned fonts`.

### Task 2: Cards drawn with outlined text

**Files:**
- Modify: `cards/Svg.scala`, `cards/CardSvg.scala` and `cards/Cards.scala` (same package as Task 1).
- Test: `CardsSpec.scala`, `CardSvgSpec.scala`

**Interfaces:**
- Consumes: Task 1's `Glyphs` and `FontGlyphs`.
- Produces:
  - `enum TextForm { case Text; case Outlines(glyphs: Glyphs) }`;
  - `CardSvg.render(card, look, shape, measure, form: TextForm): String`; the old four-argument
    `render` is `TextForm.Text`;
  - `Cards.render(…, form: TextForm)` with the same overload rule;
  - `Svg.outlined(id: String, d: String, fill: String, opacity: Double): Element`, a `path`.

- [ ] **Step 1: Write the failing tests:**
  - "keeps the folder's cards byte for byte": `Cards.render` without a form, and with
    `TextForm.Text`, equal the SVGs the specs pin today (reuse `CardsSpec`'s fixture);
  - "outlines every text": with `TextForm.Outlines(FontGlyphs(fonts))`, the four SVGs contain no
    `<text` and no `<tspan`. Each text layer's `id` is on a `path`, with the same fill and
    opacity;
  - "anchors an end-aligned text at its right edge": a views text's path starts at
    `x - width`. Compare the smallest x of its path with `x - measure.width(views, …)`, within the
    glyph's left side bearing.
- [ ] **Step 2: Run** `botsPopular/testOnly *CardsSpec *CardSvgSpec`. Expected: compile failure.
- [ ] **Step 3: Implement.** Where `CardSvg` calls `Svg.text` or `Svg.lines`, under `Outlines`:
  - call `Svg.outlined` with `glyphs.outline` at the same x and baseline;
  - for `Anchor.End`, pass `x - glyphs.width(...)`;
  - for each line of `lines`, use its own baseline (`y + index * lineHeight`) and join the lines'
    path data into one `d`.
  - Apply `Svg`'s XML filter (`allowed`) to the text before outlining.
- [ ] **Step 4: Run** the same specs. Expected: PASS.
- [ ] **Step 5: Commit** with the message `Popular cards: text as outlines for publishing`.

### Task 3: What is published: the page, the diff, the files

**Files:**
- Create: `bots/popular/core/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/publish/ListPage.scala`
- Create: `.../publish/PageDiff.scala`
- Create: `.../publish/CardFiles.scala`
- Modify: `bots/popular/core/src/main/resources/ua/org/wikimedia/mediawiki4s/bots/popular/labels/uk.tsv`
- Test: `.../publish/ListPageSpec.scala`, `PageDiffSpec.scala`, `CardFilesSpec.scala` (under
  `bots/popular/core/src/test/scala/...`)

**Interfaces:**
- Produces:
  - `object ListPage { val Open = "<!-- mediawiki4s-popular -->"; val Close = "<!-- /mediawiki4s-popular -->"; def created(list: String): String; def replaced(current: String, list: String): Either[String, String]; def summary(wiki: String, from: LocalDate, to: LocalDate): String }`;
  - `object PageDiff { def lines(before: Option[String], after: String): Vector[String] }`, whose
    lines start with `"  "`, `"- "` or `"+ "`;
  - `final case class CardFile(name: String, look: Look, shape: Shape, description: String)`;
  - `object CardFiles { def name(prefix: String, look: Look, shape: Shape, from: LocalDate, to: LocalDate): String; def nameProblem(prefix: String): Option[String]; def defaultPrefix(wiki: String, from: LocalDate, to: LocalDate): String; def description(in: CardDescription): String }`;
  - `final case class CardDescription(wiki: String, from: LocalDate, to: LocalDate, today: LocalDate, author: String, listPage: Option[String], licence: String, categories: Vector[String], logos: Vector[String])`.

- [ ] **Step 1: Write the failing tests:**
  - `ListPageSpec`:
    - `created(list)` is `Open + "\n" + list + Close + "\n"`, `list` ending in `\n` as
      `Render.list` writes it;
    - `replaced("intro\n" + Open + "\nold\n" + Close + "\noutro", list)` is
      `Right("intro\n" + Open + "\n" + list + Close + "\noutro")`;
    - each of these gives `Left` naming the markers: no markers; only `Open`; only `Close`;
      `Close` before `Open`; two `Open`s; two pairs;
    - the text outside the markers comes back byte for byte, with CRLF line ends and with no
      newline after `Close`;
    - `summary("uk.wikipedia", 2026-01-01, 2026-12-19)` uses the `publish.summary` text of
      `uk.tsv` with `{from}` and `{to}` as ISO dates, and English is
      `Most read articles, {from} to {to} (mediawiki4s popular bot)`.
  - `PageDiffSpec`:
    - common leading and trailing lines are cut down to at most 2 lines of context on each side
      (`"  "`);
    - the changed middle comes as `-` lines, then `+` lines;
    - `before = None` gives only `+` lines;
    - equal texts give `Vector.empty`.
  - `CardFilesSpec`:
    - `name("Prefix", Look.Blue, Shape.Square, 2026-01-01, 2026-12-31)` is
      `Prefix blue square 2026.svg`;
    - a period other than a whole year gives `Prefix codex story 2026-03-01–2026-03-31.svg`
      (U+2013);
    - `nameProblem` refuses each of `# < > [ ] | { } / : \`, a control character, and a name over
      240 UTF-8 bytes, naming the character or the length;
    - `defaultPrefix` is `card.file.prefix` from the labels, else `CardText.title`;
    - `description(...)` holds, in this order:
      `=={{int:filedesc}}==`, `{{Information`, `|description={{en|1=…}}` (and `{{uk|1=…}}` for
      `uk.wikipedia`, from `card.description` with `{wiki}`, `{from}`, `{to}`), `|date=` today
      ISO, `|source=` naming `[https://github.com/UkrainianWiki/mediawiki4s mediawiki4s]` and,
      when given, `[[:{language}:{listPage}]]` as an interwiki to the counted wiki's page,
      `|author=[[User:{author}|{author}]]`, `}}`, `=={{int:license-header}}==`,
      `{{Cc-by-sa-4.0}}`, `{{Wikimedia trademark}}`, then one `{{Derived from|…}}` naming every
      logo file, then `[[Category:{c}]]` per category;
    - a licence given as `{{X}}` or as `X` both write `{{X}}`.
- [ ] **Step 2: Run** `botsPopular/testOnly *ListPageSpec *PageDiffSpec *CardFilesSpec`.
  Expected: compile failure.
- [ ] **Step 3: Implement** with the `Labels.read` file reading that `CardText.forWiki` already
  does; factor one `Labels.texts(wiki): Map[String, String]` and use it in both places. Add to
  `uk.tsv` the keys `publish.summary`, `card.description` and `card.file.prefix`. Before writing
  `description`, check that `Template:Wikimedia trademark` and `Template:Derived from` exist on
  Commons, by reading their pages (read-only). If one does not, use the template Commons uses on
  `File:Wikipedia-logo-v2.svg` and record the ruling.
- [ ] **Step 4: Run** the same specs. Expected: PASS.
- [ ] **Step 5: Commit** with the message `Popular publishing: the list's page, its diff, the cards' names and descriptions`.

### Task 4: The options

**Files:**
- Modify: `bots/popular/core/.../Options.scala` and
  `bots/popular/cli/src/main/scala/.../cli/CommandLine.scala`
- Modify: `bots/popular/ui/src/main/scala/.../ui/RunForm.scala` (it builds `Options`, with
  `publish = None`)
- Test: `OptionsChecksSpec.scala`, and the cli's `CommandLineSpec.scala`

**Interfaces:**
- Produces:
  - `final case class Publish(listPage: Option[String], cards: Option[CardPublish], confirm: Boolean)`;
  - `final case class CardPublish(prefix: Option[String], licence: String, categories: Vector[String], replace: Boolean)`;
  - the field `Options.publish: Option[Publish]`, which goes last;
  - `Field.PublishList`, `Field.PublishCards` and `Field.CardPrefix`;
  - `CardPublish.DefaultLicence = "Cc-by-sa-4.0"`.
- The command line flags:
  - `--publish-list {page}`;
  - `--publish-cards`, `--card-prefix {text}`, `--card-licence {template}` and
    `--card-category {name}` (repeatable), and `--replace-cards`;
  - `--confirm`.

- [ ] **Step 1: Write the failing tests:**
  - `CommandLineSpec`:
    - `--publish-list Page --confirm` gives `Publish(Some("Page"), None, true)`;
    - `--cards d --publish-cards --card-category A --card-category B` gives
      `CardPublish(None, "Cc-by-sa-4.0", Vector("A", "B"), false)`;
    - each of these is a usage error naming the flags: `--confirm` alone; `--replace-cards`,
      `--card-prefix`, `--card-licence` or `--card-category` without `--publish-cards`;
      `--publish-cards` without `--cards`.
  - `OptionsChecksSpec`:
    - a blank list page is refused, and so is one holding `# < > [ ] | { }`;
    - a `--card-prefix` that `CardFiles.nameProblem` refuses is refused with its text;
    - the default prefix of the wiki and period is checked the same way when no prefix is given;
    - none of these rules fires without `publish`.
- [ ] **Step 2: Run** `botsPopular/testOnly *OptionsChecksSpec` and
  `botsPopularCli/testOnly *CommandLineSpec`. Expected: compile failure.
- [ ] **Step 3: Implement** the flags in decline as the `cards` group is (`mapValidated` for the
  "needs" rules), and the value rules in `Options.problems` with `flagName` entries. The UI's
  `RunForm` passes `None`: the app's publishing is a later pull request.
- [ ] **Step 4: Run** the same specs and `botsPopularUi/testOnly *RunFormSpec`. Expected: PASS.
- [ ] **Step 5: Commit** with the message `Popular publishing: the options and their rules`.

### Task 5: The engine's publishing step

**Files:**
- Create: `bots/popular/core/.../publish/Publishing.scala`
- Modify: `Engine.scala`
- Test: `EngineSpec.scala`, and a new `bots/popular/core/src/test/.../FakePublishing.scala`

**Interfaces:**
- Consumes: Tasks 2–4.
- Produces:
  - the port: `trait Publishing { def account: Option[String]; def saveList(page: String, list: String, summary: String): ListSaved; def cardsExisting(names: Vector[String]): Set[String]; def uploadCard(file: CardFile, svg: Array[Byte], replace: Boolean): CardUploaded }`;
  - `enum ListSaved { case Saved, Unchanged, DryRun(before: Option[String], after: String); case Refused(why: String) }`;
  - `enum CardUploaded { case Uploaded, Unchanged, DryRun; case Stopped(why: String) }`;
  - `Engine(sources, tell, publishing: Option[Publishing])`; the two-argument constructor stays
    and gives `None`.
- Outcomes: a refusal or a stop in publishing tells its line and makes the run
  `Outcome.Incomplete` (update its scaladoc: "the list was written, but the suggested names, the
  cards or a publication were not").

- [ ] **Step 1: Write the failing `EngineSpec` cases** on `FakePublishing`, which records calls
  and is scripted per page and per file:
  - with `--publish-list P`, after the list, the table and the cards are written, `saveList`
    receives `Render.list(…, Format.Wiki, …)` and `ListPage.summary`;
  - a dry run tells `page P:` and then `PageDiff.lines` one per line;
  - `Saved` tells `saved P`, and `Refused(why)` tells `P not saved: {why}` and gives
    `Incomplete`;
  - with `--publish-cards`:
    - `cardsExisting` is asked once with the four names before any upload;
    - an existing name without `replace` tells `{name} exists on Commons: give --replace-cards`
      and uploads none;
    - otherwise each card goes up with its outlined SVG (`TextForm.Outlines`, no `<text`) and its
      description;
    - a dry run tells each name and its description page;
    - a `Stopped(why)` tells it, uploads no further card and gives `Incomplete`;
  - cards that failed to draw are not published, and neither is a list cut short (`Short`) or a
    review in conflict;
  - the description's `listPage` is set only when `--publish-list` is given, and its `author` is
    `publishing.account`.
- [ ] **Step 2: Run** `botsPopular/testOnly *EngineSpec`. Expected: compile failure.
- [ ] **Step 3: Implement.**
  - `written` publishes after the cards: the list first, then the cards.
  - The cards' outlines are drawn from the same `CardAssets`. Load them once and share them with
    the folder's cards.
- [ ] **Step 4: Run** `botsPopular/test`. Expected: PASS.
- [ ] **Step 5: Commit** with the message `Popular publishing: the engine's step behind a port`.

### Task 6: Live publishing and the command line's wiring

**Files:**
- Create: `bots/popular/core/.../publish/LivePublishing.scala`
- Modify: `bots/popular/cli/.../cli/Main.scala`
- Test: `.../publish/LivePublishingSpec.scala` (`ScriptedBackend`, a logged-in session as
  `TestSession.loggedIn` scripts it; reuse `EditTesting`'s step helpers if they are reachable
  from the bots' tests, else script the steps)

**Interfaces:**
- Consumes: Task 5's port, `Sites.open`, `BotConfig.forSite`, `wiki.pages.edit`,
  `wiki.pages.exists`, `wiki.pages.upload`, and `Upload.publish`.
- Produces:
  - `object LivePublishing { def open(publish: Publish, wiki: String, backend: Backend[Identity], userAgent: UserAgent, credentials: Option[Credentials], tell: String => Unit): LivePublishing }`;
  - `LivePublishing extends Publishing with AutoCloseable`.

- [ ] **Step 1: Write the failing tests:**
  - "refuses --confirm without credentials": with `credentials = None` and `confirm`, `open`
    throws a `UsageError`, so `RunFailure.Usage` reports it, and nothing is sent;
  - "checks the rights before anything is counted": a login whose `userinfo` lacks `upload` (with
    cards), `reupload` (with `replace`), or `edit` (with a list page) fails `open` with a usage
    error naming the right and the grant to add, and logs out;
  - "saves between the markers guarded by its read": a scripted read of the page with markers,
    then one `edit` request with `baserevid`, `starttimestamp` and `nocreate`, whose `text` is
    `ListPage.replaced`;
  - after an `editconflict` answer, the page is read again and the transform re-applied, and the
    text outside the markers from the second read is kept (Review Focus 2);
  - "creates a missing page with createonly": the read gives no page, then `Edit` with
    `createonly` and `ListPage.created`; an `articleexists` answer is `Refused` naming it;
  - a page without markers is `Refused`, and no edit is sent;
  - "a dry run sends no write": under `confirm = false` the backend sees the reads only; the
    result is `DryRun(before, after)` for the list and `DryRun` for each card;
  - "uploads a new card": `exists` reads `File:{name}` on Commons; the upload is one request
    (`chunkSize` at least the file's length), with `text` the description and `comment` the
    summary;
  - "replaces with --replace-cards": an `exists` warning with a `filekey` leads to
    `Upload.publish(UploadParams(name).filekey(key).ignorewarnings())`; a `duplicate` warning, or
    any other warning beside `exists`, gives `Stopped` naming the warnings; `nochange` gives
    `Unchanged`.
- [ ] **Step 2: Run** `botsPopular/testOnly *LivePublishingSpec`. Expected: compile failure.
- [ ] **Step 3: Implement.**
  - `open` makes the wiki's and Commons' configurations through `BotConfig.forSite` (Commons as
    `Site.wikimedia("commons.wikimedia", "https://commons.wikimedia.org")`), with
    `dryRun = !confirm` and `onDryRun` left silent, since the engine tells the diff.
  - It logs in with `Sites.open(…, writers = 1)` when credentials are set; a dry run without them
    reads anonymously through `Sites.anonymous`.
  - `account` is the login's user name.
  - `Main.run` opens `LivePublishing` before `Engine.run` when `options.publish` is set, so the
    login and the rights are checked before any download, and closes it in `finally`.
  - The list's read and save happen in one `wiki.pages.edit` call. Its transform throws a
    `MarkersMissing(why)`, which `saveList` turns into `Refused`. `EditError.Missing` goes on to a
    `createonly` `Edit`. Each other `EditError` is `Refused` with `SafeError.describe`.
- [ ] **Step 4: Run** `botsPopular/test botsPopularCli/test`. Expected: PASS.
- [ ] **Step 5: Commit** with the message `Popular publishing: the live writes and the command line's login`.

### Task 7: A container run of the list

**Files:**
- Create: `bots/popular/core/src/test/scala/.../publish/PublishContainerSpec.scala` (tagged
  `Container`)

- [ ] **Step 1: Write the spec.** It runs `LivePublishing` over the container wiki
  (`ContainerWiki`'s bot credentials and loopback check; build the `Wiki` directly, not through
  `Site.wikimedia`):
  - it creates a page under a run-unique title with `createonly` and reads it back as
    `ListPage.created`;
  - it adds text around the markers as `ExampleVandal`, publishes a second list, and reads back the
    outside text unchanged with the new list inside;
  - a page without markers is refused, and its revision id does not change.
- [ ] **Step 2: Run** it against the container. Bring the container up with
  `scripts/mediawiki-container.sh up`, then run
  `eval "$(scripts/mediawiki-container.sh env)"` and the spec in one shell, without printing the
  environment. Expected: PASS. Then run `down`. If Docker is not available, record that the spec
  was not run, and the reason.
- [ ] **Step 3: Commit** with the message `Popular publishing: a container run of the list`.

### Task 8: Documents

**Files:**
- Modify: `bots/popular/README.md`, `bots/README.md`, `CLAUDE.md` (the `botsPopular` entry, and
  the module list's "it reads only"), and `bots/popular/cli/.../Main.scala`'s scaladoc.

- [ ] **Step 1: Write the documents.**
  - The README gets a "Publishing" section: the flags; the dry run and `--confirm`; the
    credentials and the grants a bot password needs (edit existing pages, create pages, upload new
    files, upload and replace files); the markers with an example page; the file names and the
    description page; and what is not published (the sheet, the review table).
  - Its known gaps:
    - a replaced file keeps its old description page (`text` applies only to a new file);
    - the trademark template is the one named in Task 3;
    - the app's publishing comes in a later pull request.
  - CLAUDE.md says the bot writes only with `--publish-list` or `--publish-cards` and
    `--confirm`.
- [ ] **Step 2: Run** the whole build:
  `timeout 3000 sbt -J-Xmx6G -Dsbt.server.forcestart=false scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck botsPopularCli/assembly`
  (each task its own argument).
  Expected: `[success]`, and no `OutOfMemoryError`.
- [ ] **Step 3: Commit** with the message `Popular publishing: documents`.

## Left out on purpose

- The app's two additions from PR 2 of the desktop design (`popular ui --no-browser` and stopping
  when stdin closes) were not part of #74. They go in the native-executable or the app pull
  request, where they are first needed.
- Publishing from the UI, which belongs to the sign-in pull request (6).
- The sheet (`cards.csv`) and the review table are not published.
