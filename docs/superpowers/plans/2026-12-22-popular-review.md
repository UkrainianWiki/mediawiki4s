# The popular bot's review table Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every editorial decision of a list (what to leave out, how a card names an article) lives in one TSV table the person edits, and every count that shapes the output is a parameter.

**Architecture:** The run counts `--top` + `--spare` articles with no exclusions, reads the review table (`--review`), applies its decisions by page id else title (`Review`, pure), and writes the list, the rewritten table (`--review-out`) and the cards from the list. `sbt botsPopular/assembly` builds one jar of the bot (sbt-assembly). The table's reader and writer (`ReviewTable`) and the application (`Review`) live in a new package `bots.popular.review`; the mobile flag (`MobileFlag`) and the card rows (`CardSvg.RowRange`) become parameters. The built-in exclusions, `--exclude`, `--names` and `--no-default-exclusions` go.

**Tech Stack:** Scala 3.9, decline, scalatest (FlatSpec), the bot's existing ports (`PageDirectory`, `ViewSource`) and card code.

**Spec:** `docs/superpowers/specs/2026-12-22-popular-review-design.md`

## Global Constraints

- Paths below are under `bots/popular/src/{main,test}/scala/ua/org/wikimedia/mediawiki4s/bots/popular/` (written `{main}/` and `{test}/`).
- The numbers on a list, a card or the table come from the count, never from the table read in.
- Table columns, in this order when written: `place`, `page_id`, `title`, `readers`, `all_traffic` (only with `--all-traffic`), `mobile`, `flag`, `suggested_name`, `card_name`, `leave_out`; the flag's text is `perhaps not readers`.
- Defaults: `--top` 50, `--spare` 50, `--card-rows` 10, `--flag-mobile-below` 5, `--flag-mobile-above` 95.
- Short list message, exactly: `list short by {n}: raise --spare`.
- Code style (CONTRIBUTING.md, the bots' scalafix): no `var`, `null`, `return`, tuple accessors or qualified names; no default arguments (overloads); named constants for magic numbers; `.toString` in interpolations (`-Wtostring-interpolated`); direct style.
- Privacy: no names of people, accounts or local paths in files or commits; test data uses `xx.wikipedia`, `ExampleUser` and invented titles.
- Each task's test command: `sbt --client "botsPopular/test"`; before the pull request also `sbt --client "scalafmtCheckAll; scalafmtSbtCheck; scalafixAll --check; test"` (start the server with `JAVA_OPTS="-Xmx6g -Xss4m"`).
- Commits end with the session's attribution lines; never `--no-verify`.

## Review Focus

1. A table as a spreadsheet exports it: a byte-order mark, CRLF line ends, trailing empty cells dropped from short rows, columns reordered, a column of the person's own. Expected: read as the same decisions (Task 3).
2. Two rows of the read table for one article (the same `page_id`, or the same title on rows without one). Expected: a usage error naming the file and the title, never a silent pick (Task 3).
3. An article renamed since the table was written: its row has the old title and the page id. Expected: matched by id, the decision kept, the new title written (Task 4).
4. `--review` and `--review-out` naming one file. Expected: read whole before written, kept rows survive; `--review-out` equal to `--out` or a card file is refused (Task 5).
5. A cell of spaces in `leave_out` or `card_name`. Expected: empty, so the article stays and the suggestion names it (Task 3).

---

### Task 1: The mobile flag as parameters

**Files:**
- Create: `{main}/MobileFlag.scala`
- Modify: `{main}/Model.scala` (remove `Ranked.isLopsided`, `FewMobile`, `MostMobile`), `{main}/Render.scala`, `{main}/Options.scala`, `{main}/Main.scala`
- Test: `{test}/MobileFlagSpec.scala`, `{test}/OptionsSpec.scala`, `{test}/RenderSpec.scala` if it exists, else the render cases in `RunSpec.scala`

**Interfaces:**
- Produces: `final case class MobileFlag(below: Int, above: Int) { def flags(views: Views): Boolean }`, `MobileFlag.Default = MobileFlag(5, 95)`; `Options.flag: MobileFlag`; `Render.list(ranking, format, labels, flag)`, `Render.notes(report, flag)`.

- [ ] **Step 1: Write the failing tests**

```scala
"flags" should "mark a share under below or over above, in whole percents" in {
  MobileFlag.Default.flags(Views(96, 4)) shouldBe true   // 4 %
  MobileFlag.Default.flags(Views(95, 5)) shouldBe false  // exactly 5 %
  MobileFlag.Default.flags(Views(4, 96)) shouldBe true
  MobileFlag(10, 90).flags(Views(92, 8)) shouldBe true
  MobileFlag(10, 90).flags(Views(0, 0)) shouldBe true    // no views: share 0
}
```

OptionsSpec: `parse("--year", "2025", "--flag-mobile-below", "10", "--flag-mobile-above", "90")` gives `flag = MobileFlag(10, 90)`; the defaults case gives `MobileFlag.Default`; `refused("--year", "2025", "--flag-mobile-below", "95", "--flag-mobile-above", "5")` contains `--flag-mobile-below is less than --flag-mobile-above`; `refused(... "--flag-mobile-above", "101")` contains `0 to 100`. Render: a text list with a row of 8 % mobile and `MobileFlag(10, 90)` ends that row's share with ` ?`; with `MobileFlag.Default` it does not.

- [ ] **Step 2: Run them; expect compile failures naming `MobileFlag`**

Run: `sbt --client "botsPopular/testOnly *MobileFlagSpec *OptionsSpec"`

- [ ] **Step 3: Implement.** `flags` compares `views.mobileShare * 100` (unrounded) with `below` (strictly less) and `above` (strictly more). Two decline options of `Int`, each validated `0 to 100`, joined and validated `below < above`. `Render.text` and `Render.notes` call `flag.flags(row.views)` where they called `row.isLopsided`.

- [ ] **Step 4: Run `sbt --client "botsPopular/test"`; expect all pass**

- [ ] **Step 5: Commit** `Popular bot: the mobile flag's cut-offs as parameters`

### Task 2: The rows of a card as a parameter

**Files:**
- Modify: `{main}/cards/CardSvg.scala`, `{main}/cards/Cards.scala`, `{main}/Options.scala` (`CardOptions`), `{main}/Main.scala`
- Test: `{test}/cards/CardSvgSpec.scala`, `{test}/cards/CardsSpec.scala`, `{test}/OptionsSpec.scala`

**Interfaces:**
- Produces: `CardSvg.RowRange: Range` (starts at 1), `CardSvg.DefaultRows = 10`, `CardSvg.MinTextSize = 12.0`, `private[cards] def smallestText(shape: Shape, slots: Int): Double`; `Card(text, rows, logos, slots: Int)`; `Cards.write(folder: Path, rows: Vector[Ranked], names: Vector[String], text, logos, fonts, barWidth: Option[Int], slots: Int): Written`; `Cards.skipped(rows: Vector[Ranked]): Option[String]`; `CardOptions(folder, names, barWidth, rows: Int)`. `CardSvg.CardRows` is removed.

- [ ] **Step 1: Write the failing tests**

CardSvgSpec:
```scala
"RowRange" should "keep every text of a row legible on both shapes, and end where it stops" in {
  CardSvg.RowRange.start shouldBe 1
  CardSvg.RowRange.contains(CardSvg.DefaultRows) shouldBe true
  for n <- CardSvg.RowRange; shape <- Shape.values do
    CardSvg.smallestText(shape, n) should be >= CardSvg.MinTextSize
  Shape.values.map(CardSvg.smallestText(_, CardSvg.RowRange.end + 1)).min should be < CardSvg.MinTextSize
}
```
plus "draw as many bars as rows, at the pitch of `slots`": render a card of 3 rows with `slots = 12` and of 12 rows with `slots = 12`; both parse as XML, the first has 3 bars and its bars as tall as the second's. CardsSpec: the sheet has `1 + min(rows, slots)` lines with `slots = 5`. OptionsSpec: `--cards dir --card-rows 5` gives `rows = 5`; refused: `--card-rows 0`, `--card-rows {RowRange.end + 1}` (message names the range), `--card-rows 5` without `--cards` (`need --cards`), `--top 4 --cards dir --card-rows 5` (`--card-rows is at most --top`).

- [ ] **Step 2: Run `sbt --client "botsPopular/testOnly *CardSvgSpec *CardsSpec *OptionsSpec"`; expect compile failures**

- [ ] **Step 3: Implement.** The pitch is `(rowsBottom - rowsTop) / slots`; the rank slot measures `slots.toString` instead of `"10"`. `smallestText` is the least size any text of a row may be set in on that shape: the rank and views text, and a name at its smallest (`× WrapShare × SmallestShare`, inside the bar on the square, above it on the story), with the factors the layout uses. `RowRange` is `1 to N`, N the largest count whose `smallestText` stays at or above `MinTextSize` on both shapes; compute N from the code's factors and write it as a literal in the capitalised val (expected about 11 with today's factors). `Cards.write` takes the list's rows and `slots` and draws `rows.take(slots)`. `--card-rows` defaults to `DefaultRows`.

- [ ] **Step 4: Run `sbt --client "botsPopular/test"`; expect all pass**

- [ ] **Step 5: Commit** `Popular bot: the rows of a card as a parameter`

### Task 3: The review table's reader and writer

**Files:**
- Create: `{main}/review/ReviewTable.scala` (package `ua.org.wikimedia.mediawiki4s.bots.popular.review`)
- Test: `{test}/review/ReviewTableSpec.scala`

**Interfaces:**
- Produces:
```scala
final case class Decision(pageId: Option[Long], title: String, cardName: Option[String], leaveOut: Option[String])
final case class TableRow(place: Option[Int], pageId: Option[Long], title: String, readers: Option[Long],
    allTraffic: Option[Long], mobile: Option[Int], flagged: Boolean, suggestedName: Option[String],
    cardName: Option[String], leaveOut: Option[String])
object ReviewTable:
  val Columns: Vector[String]
  val Flag: String = "perhaps not readers"
  def read(lines: Seq[String], file: String): Either[String, Vector[Decision]]
  def write(rows: Vector[TableRow], allTraffic: Boolean): String
```

- [ ] **Step 1: Write the failing tests**

- "read the decisions by header, whatever the order": header `leave_out\ttitle\tnotes\tpage_id\tcard_name`, a row `technical\tExample_Page\tmine\t12\t` gives `Decision(Some(12), "Example Page", None, Some("technical"))`.
- "read a spreadsheet's export": the same table with a leading `\uFEFF`, `\r` at line ends, a row cut after `title` (fewer cells than the header), blank lines and `# note` lines: same decisions, the short row's missing cells `None`.
- "read a cell of spaces as empty": `leave_out` and `card_name` of `"  "` give `None`.
- "refuse a header without title or leave_out": `Left` containing the file name and the missing column.
- "refuse a page_id that is not a whole number": `Left` containing `{file}:{line}`.
- "refuse two rows for one article": two rows with page id 12, and (separately) two rows titled `Example Page` without ids: `Left` containing the file and `Example Page`.
- "write the columns in order, all_traffic only when counted": `write(Vector(row), allTraffic = false)` is the header without `all_traffic` and one line; `None` cells are empty, `flagged` writes `perhaps not readers`; a tab or line break inside a name is written as a space.
- "read back what it writes": `read(write(rows, true).linesIterator.toVector, "t")` gives each row's page id, title, card name and leave-out.

- [ ] **Step 2: Run `sbt --client "botsPopular/testOnly *ReviewTableSpec"`; expect compile failure**

- [ ] **Step 3: Implement `ReviewTable`.** The first line not blank and not `#` is the header; cells are split on tabs, trimmed, a leading BOM and trailing `\r` dropped; `_` in a title reads as a space; a row without a title is refused with its line; duplicates are found by page id when present, else by title. Lines end with `\n`, the text with one.

- [ ] **Step 4: Run `sbt --client "botsPopular/test"`; expect all pass**

- [ ] **Step 5: Commit** `Popular bot: the review table's reader and writer`

### Task 4: Applying the review to a count

**Files:**
- Create: `{main}/review/Review.scala`
- Test: `{test}/review/ReviewSpec.scala`

**Interfaces:**
- Consumes: `Decision`, `TableRow` (Task 3); `MobileFlag` (Task 1); `Ranked`, `Selection`, `LeftOut`, `Reason.Excluded` (`Model.scala`).
- Produces:
```scala
final case class Reviewed(list: Vector[Ranked], leftOut: Vector[LeftOut], cardNames: Map[Long, String],
    kept: Vector[Decision], shortBy: Int, spareUnused: Int)
object Review:
  def apply(counted: Vector[Ranked], decisions: Vector[Decision], selection: Selection): Reviewed
  def table(counted: Vector[Ranked], decisions: Vector[Decision], suggested: Map[Long, String], flag: MobileFlag): Vector[TableRow]
  def notes(reviewed: Reviewed, selection: Selection): Vector[String]
```

- [ ] **Step 1: Write the failing tests** (counted rows `One` … `Six`, ids 1 to 6, views falling)

- "leave out what the table says, by page id first": decision `Decision(Some(2), "Old Two", None, Some("technical"))`, `Selection.Top(3)`: `list` is ids 1, 3, 4; `leftOut` is `LeftOut("Two", views of 2, Reason.Excluded("technical"))`.
- "match by title a row without page id": `Decision(None, "Three", None, Some("x"))` leaves 3 out.
- "say how short the list is": `Top(5)` with 2 and 3 left out from six rows: `shortBy = 1`; `Top(3)` with none left out: `shortBy = 0`, `spareUnused = 3`.
- "keep the rows the count lacks": `Decision(Some(99), "Gone Page", None, Some("technical"))` is in `kept` and leaves nothing out.
- "take a card name": `Decision(Some(1), "One", Some("Uno"), None)` gives `cardNames = Map(1L -> "Uno")`.
- "list every article of the threshold": `Selection.AtLeast(views of 4)` with 2 left out lists 1, 3, 4 and `shortBy = 0`.
- "write the table": `table` gives the counted rows with `place` 1 to 6, the readers, mobile as a whole percent, `flagged` by the flag, `suggestedName` from the map, the decision's `cardName` and `leaveOut`, the new title for a row matched by id (`Two`, not `Old Two`), then the kept rows with `place`, numbers and suggestion empty.
- "note what the review did": `notes` holds `list: 3 of 3 articles (1 left out, 2 spare unused)`, `card name: One -> Uno` and `rows of the review not in this count: 1`.

- [ ] **Step 2: Run `sbt --client "botsPopular/testOnly *ReviewSpec"`; expect compile failure**

- [ ] **Step 3: Implement `Review`.** A row's decision: the decision whose `pageId` is the row's id, else one without a `pageId` whose title is the row's title. `list` is the counted rows without a `leaveOut`, the first `count` of them for `Top`, every one for `AtLeast` (the count already stops at the threshold). `spareUnused` counts the counted rows after the last listed one.

- [ ] **Step 4: Run `sbt --client "botsPopular/test"`; expect all pass**

- [ ] **Step 5: Commit** `Popular bot: apply the review table to a count`

### Task 5: The run counts the spare rows and takes the table

**Files:**
- Modify: `{main}/Ranker.scala`, `{main}/Model.scala` (remove `Exclusions`, `Ranking.unusedExclusions`; `Ranking(rows, deleted: Vector[LeftOut])`), `{main}/Run.scala` (remove `wikiExclusions`, `exclusions`), `{main}/Options.scala`, `{main}/Main.scala`, `{main}/Render.scala`, `{main}/cards/DisplayNames.scala` (remove `read` and the `overrides` parameter)
- Delete: `bots/popular/src/main/resources/ua/org/wikimedia/mediawiki4s/bots/popular/exclusions/uk.wikipedia.tsv`
- Test: `{test}/RankerSpec.scala`, `{test}/RunSpec.scala`, `{test}/OptionsSpec.scala`, `{test}/cards/DisplayNamesSpec.scala`, `{test}/review/ReviewFilesSpec.scala`

**Interfaces:**
- Consumes: Tasks 1 to 4.
- Produces: `Ranker(tally, directory)`; `Run(options, counts, views, directory)`; `Options(wiki, from, to, selection, spare: Int, allTraffic, review: Option[Path], reviewOut: Option[Path], flag, format, out, cache, connections, cards)` with `def counted: Selection` (`Top(top + spare)` or the `AtLeast`); `CardOptions(folder, barWidth, rows)`; `DisplayNames.names(titles, source, language)`; `ReviewFiles.read(path: Path): Either[String, Vector[Decision]]` in `review/`; `Render.list(rows: Vector[Ranked], format, labels, flag)` (the reviewed list, numbered from 1); `Render.notes(report, reviewed, flag)`: the period, the check, the flagged rows of the list, every left-out article (the review's, then `report.ranking.deleted`) with its views and reason, then `Review.notes`.

- [ ] **Step 1: Write the failing tests**

- RankerSpec: the exclusion cases go; ranking `Top(n)` gives the first n with deleted pages in `deleted`.
- RunSpec: with `spare = 1` and `Selection.Top(1)` the report holds two rows, each with all traffic when asked.
- OptionsSpec: the defaults case has `spare = 50`, `review = None`, `reviewOut = None`; `--spare 0` is read; refused: `--spare -1`, `--min-views 10 --spare 5` (`--spare goes with --top`), `--exclude f`, `--names f` and `--no-default-exclusions` (unknown options), `--out t.tsv --review-out t.tsv` and `--cards d --review-out d/cards.csv` (`--out, --review-out and the cards' files are all different`); `--review t.tsv --review-out t.tsv` is read.
- ReviewFilesSpec: a missing file gives `Left` naming it; a file read returns `ReviewTable.read`'s result.
- DisplayNamesSpec: the `read` and override cases go.

- [ ] **Step 2: Run `sbt --client "botsPopular/test"`; expect compile failures in the changed specs**

- [ ] **Step 3: Implement.** `Run.report` ranks `options.counted`. In `Main.run`, in this order:
  1. read the review (`ReviewFiles.read`; a `Left` is a usage error, exit `Usage`) before any count;
  2. count, then `Review(report.ranking.rows, decisions, options.selection)`;
  3. when `shortBy > 0`, tell `list short by {n}: raise --spare` and exit `Failed`, writing nothing;
  4. look up suggested names (`DisplayNames.names` through `WikidataNames`, keyed by page id) for every counted row when `--review-out` is given, else for the list's first `cards.rows` when `--cards` is given, else none; a failed lookup is told (`suggested names not looked up: {Cards.describe}`), the table is written without suggestions and the cards are not written (exit `Failed`);
  5. write the list (`Render.list` of `reviewed.list`), then the table (`ReviewTable.write(Review.table(...), options.allTraffic)` to `--review-out`), then the notes (`Render.notes` with `Review.notes`), then the cards from `reviewed.list` named by `cardNames`, else the suggestion.

  The notes on cards point to the table: `name shortened on the cards: {full} -> {name}; another in card_name`, and `name cut on a card: {name}; give a shorter one in card_name`; the first only for rows without a `card_name`.

- [ ] **Step 4: Run `sbt --client "botsPopular/test"`; expect all pass**

- [ ] **Step 5: Commit** `Popular bot: the review table replaces the exclusions and the names file`

### Task 6: One jar to run the bot

The owner asked for at least a fat jar of the bot (distribution without Java stays postponed).

**Files:**
- Modify: `project/plugins.sbt` (`addSbtPlugin("com.eed3si9n" % "sbt-assembly" % "2.5.0")`), `build.sbt` (the `botsPopular` settings only), `.github/workflows/build.yml` (the `build` job)

**Interfaces:**
- Produces: `sbt botsPopular/assembly` writes `bots/popular/target/mediawiki4s-popular.jar`, run as `java -jar mediawiki4s-popular.jar {options}` on Java 21.

- [ ] **Step 1: Add the plugin and the settings:** `assembly / assemblyJarName := "mediawiki4s-popular.jar"`, `assembly / assemblyOutputPath` under the project's `target/` (no Scala version in the path), the main class from `Compile / mainClass`, `assembly / test := {}` (CI's `test` runs them), and a merge strategy that discards `module-info.class` (also under `META-INF/versions/`), keeps the first of the libraries' `LICENSE`/`NOTICE` files under their own folder names (`MergeStrategy.rename`), concatenates `META-INF/services/*` with `filterDistinctLines`, and falls back to the plugin's default. No other project gets an assembly.

- [ ] **Step 2: Build it and run it**

Run: `sbt --client "botsPopular/assembly"`, then `java -jar bots/popular/target/mediawiki4s-popular.jar --help; echo "exit $?"`
Expected: the jar is written without a deduplicate error; the help lists `--review`, `--spare` and `--card-rows`; `exit 0`. Then `unzip -l` of the jar shows `ua/org/wikimedia/mediawiki4s/bots/popular/labels/` and no `module-info.class` at its root.

- [ ] **Step 3: Check it in CI:** a step after `Test` in the `build` job, named `Bot jar`: `sbt -Dsbt.color=false botsPopular/assembly && java -jar bots/popular/target/mediawiki4s-popular.jar --help > /dev/null`.

- [ ] **Step 4: Run `sbt --client "botsPopular/test"`; expect all pass**

- [ ] **Step 5: Commit** `Popular bot: one jar to run it`

### Task 7: The guide, the checks and a run on 2026

**Files:**
- Modify: `bots/popular/README.md` (the options table; "What a person decides" becomes the review table's workflow, from the spec's "The run", with the six titles of the removed resource as the first table's lines, each `technical traffic: left out of the 2025 list`, citing http://blog.wikimedia.org.ua/2026/01/13/most-popular-2025/; the Cards section's `--names` text points to `card_name`; how to build the jar and run it with `java -jar`, Java 21 or newer), `CLAUDE.md` (the `botsPopular` entry: exclusions and `--names` replaced by the review table, the parameters)

- [ ] **Step 1: Edit the README and CLAUDE.md** as above; no `--exclude`, `--names` or `exclusions/` remains (`grep -rn -- "--exclude\|--names\|exclusions/" bots/popular CLAUDE.md` prints nothing).

- [ ] **Step 2: Run the whole build's checks**

Run: `sbt --client "scalafmtCheckAll; scalafmtSbtCheck; scalafixAll --check; test"`
Expected: success, no failed test.

- [ ] **Step 3: Run the jar on 2026 from the cache** (`java -jar bots/popular/target/mediawiki4s-popular.jar`, scratchpad paths, nothing committed): first `--wiki uk.wikipedia --from 2026-01-01 --to 2026-12-19 --top 12 --spare 8 --review-out {scratch}/review.tsv`; add `technical` to the `leave_out` of `Xnxx.com` and `search burst, cause unknown` to `Горила` in that file; run again with `--review {scratch}/review.tsv --review-out {scratch}/review.tsv --cards {scratch}/cards --card-rows 10`.
Expected: the second list is the earlier run's top 12 (Михайло Драпатий first, 529 225), the notes name both left-out articles, the table keeps both rows, and the four cards and the sheet are written.

- [ ] **Step 4: Commit** `Popular bot: the guide for the review table`
