# The popular bot's local UI Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `popular ui` serves one page on loopback that goes through the whole run (options, count,
review, card previews, outputs) over the same engine as the command line, after the bot has been
split into an engine, a UI and a command line.

**Architecture:** First, with no change in behaviour, the run's sequence moves out of `Main` into an
engine (`Engine` over a `Sources` port, typed `Outcome`s and `Event`s), the option rules move into
the engine (`Options.problems`), and `botsPopular` becomes three sbt projects. Then the UI project
adds an `html"…"` interpolator, the pinned htmx and Codex files, a guarded router on the JDK's HTTP
server, a `Workspace` that holds the one run as a value, and the handlers of the page's five steps.
The command line gains the `ui` command.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, `com.sun.net.httpserver` on virtual threads, htmx 4.0.2,
Wikimedia Codex 2.9.0 (CSS only), decline (command line), scalatest; the JDK's XML parser in the
specs.

**Spec:** `docs/superpowers/specs/2026-12-22-popular-ui-design.md` (approved), the second pull
request of `docs/superpowers/specs/2026-12-22-popular-desktop-design.md` (approved).

## Global Constraints

- Server: "The JDK's `com.sun.net.httpserver`"; "a virtual thread per request
  (`Executors.newVirtualThreadPerTaskExecutor()`)". No server library.
- Pages: "An `html"…"` interpolator … every interpolated value is escaped, and only a value that
  is already `Html` is put in as it is." No template engine.
- "No build step for the front end: no npm, no bundler, no JavaScript of the bot's own beyond htmx
  attributes."
- htmx **4.0.2** (the newest 4.0.x on 2026-12-23), `dist/htmx.min.js`, SHA-256
  `fd25ba3fe5e44768756f23862a6daa4f928192199a121e825e882e719bc8aabd`, BSD-0-Clause; Codex
  **2.9.0** `dist/codex.style.css`, SHA-256
  `e5bef377a6be29d5fc8fb6b61d8e73b3c36c9e47147ab9dc13824a95c76f49ed`, GPL-2.0-or-later. Both "kept
  in the bot's resources and served by the bot; no CDN at run time", with a note of source and
  licence beside them. Codex's classes for every component; the page's own CSS is layout only.
- Progress "is polled (`hx-trigger="every 1s"` on the progress fragment), not pushed".
- Safety: "listens on `127.0.0.1` only, on a port the system picks, and prints its address"; "Every
  address carries a random token made at start (`/{token}/…`); a request without it, or with a
  `Host` header that is not the server's own address, is refused"; "Forms post; nothing that
  changes state is a GET"; paths "used as typed".
- "One count at a time: a second `Count` while one runs is refused with a message"; "closing the
  tab does not stop it, and the page shows where it is when opened again"; "a run is a value of its
  own, never global state".
- "The review table on disk stays the record: the UI reads and writes the same TSV."
- Projects: `botsPopular` (`bots/popular/core`, the engine: no `Main`, no argument reading, no
  console, no server), `botsPopularUi` (`bots/popular/ui`, on the engine), `botsPopularCli`
  (`bots/popular/cli`, on both: decline, `Main`, the `ui` command, the one jar
  `mediawiki4s-popular.jar`). The split comes first, "with no change in behaviour".
- The command line's behaviour, options, lines and exit statuses stay as they are.
- CLAUDE.md's rules: direct style (`bots/.scalafix.conf`: no raw requests, no effect polymorphism),
  `-Wtostring-interpolated`, no `var`, `null`, `return`, tuple accessors or default arguments in
  main code, named constants, scaladoc on public members; no personal names or local paths in any
  file; neutral test data (`xx.wiki`, `example.org`).

## Review Focus

1. A second request that changes state while another runs (a second `Count` during a count; an edit
   or a `Write` during a count) must be refused with a message and leave the run as it was (Task 6,
   Task 8).
2. A count that fails (a `DumpError`, a `PageviewsError`, an `IOException`, any other exception)
   must show its failure in the progress step through `SafeError.describe`, never a stack trace or
   a credential, and leave the server ready for another `Count` (Task 6).
3. A title or card name with `&`, `<`, `>`, quotes, a TAB or a newline, typed into the page or read
   from a review table, must reach the page escaped, the SVG previews as text, and the TSV as one
   cell (Task 4, Task 7).
4. A review table path that names nothing, an empty file, a file that is not a review table, or a
   table with two rows for one article must start a new table, be refused next to its field, or
   show the conflict, and never be overwritten before the person's first edit (Task 6, Task 7).
5. An edit for a page id the current count does not hold (a stale page after a recount) must be
   answered with a message, not a failure of the server (Task 7).

---

## File Structure

Engine (`bots/popular/core/src/{main,test}/scala/ua/org/wikimedia/mediawiki4s/bots/popular/`):
everything under `bots/popular/src/` today but `Main.scala` and the decline half of `Options.scala`,
moved with `git mv`, plus:

- `Engine.scala`: `Sources`, `CardAssets`, `Event`, `Outcome`, `Engine`.
- `LiveSources.scala`: the network `Sources` (what `Main.counted`, `ranked`, `directory`,
  `suggestedNames` and the loading half of `writeCards` do today).
- `Options.scala`: `Format`, `CardOptions`, `Options`, `Field`, `Problem`, `Options.problems`.
- `cards/Cards.scala`: `render` (in memory) beside `write`.

UI (`bots/popular/ui/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/ui/`):

- `Html.scala` (the interpolator), `Assets.scala` (the pinned files), `Form.scala` (urlencoded
  bodies), `Http.scala` (`Request`, `Response`, `Routes`, `Guard`), `Server.scala` (the JDK server),
  `Workspace.scala` (the run as a value), `RunForm.scala` (the form to `Options`), `Pages.scala` (the
  page and its fragments), `Handlers.scala` (the routes of the five steps), `Ui.scala` (start, print,
  open the browser).
- Resources `ua/org/wikimedia/mediawiki4s/bots/popular/ui/assets/`: `htmx.min.js`,
  `codex.style.css`, `page.css`, `NOTICE.md`.

Command line (`bots/popular/cli/src/{main,test}/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cli/`):
`CommandLine.scala` (decline: today's `Options.parse` and `command`), `Main.scala` (outcome to exit
status, the `ui` command), `CommandLineSpec.scala` (today's `OptionsSpec`), `MainSpec.scala`.

---

### Task 1: The run's sequence as an engine call

**Files:**
- Create: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Engine.scala`,
  `LiveSources.scala`
- Modify: `Main.scala` (thin: options, `guarded`, the outcome's exit status), `cards/Cards.scala`
  (`render` and `write(folder, rendered)`)
- Test: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/EngineSpec.scala`,
  `FakeSources.scala`; `cards/CardsSpec.scala` (the existing cases through `render` + `write`)

The split of Task 3 is not done yet: this task works in `bots/popular/` as it is.

**Interfaces:**
- Produces (package `bots.popular`):
  ```scala
  /** What a run tells as it goes: a line, or a dump file counted (`done` of `total`). */
  enum Event:
    case Line(text: String)
    case Counted(file: String, done: Int, total: Int)
    /** The line the command line prints: the text, or `counted {file}`. */
    def text: String

  /** The cards' fonts and logos, loaded once. */
  final case class CardAssets(fonts: Map[Face, Array[Byte]], logos: Map[String, Logo])

  /** Where a run's data comes from: the network in a real run, fakes in the specs. */
  trait Sources:
    /** Logs in when credentials are set, then counts and ranks `options`' period. */
    def count(options: Options, tell: Event => Unit): Report
    /** The names Wikidata suggests for `rows`' articles, by page id. */
    def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName]
    /** The cards' fonts and logos; a logo Commons lacks is told and left out. */
    def cardAssets(cache: Path, tell: Event => Unit): CardAssets

  /** How a whole run ended. */
  enum Outcome:
    case Done
    case Unreadable(why: String)              // the review table: before anything is counted
    case Conflicts(titles: Vector[String])    // nothing written
    case Short(by: Int)                       // nothing written
    case Incomplete                           // the list written; names or cards not

  final class Engine(sources: Sources, tell: Event => Unit):
    def run(options: Options, decisions: Either[String, Vector[Decision]], stdout: String => Unit): Outcome
    def count(options: Options): Report
    def names(options: Options, rows: Vector[Ranked]): Option[Map[PageId, DisplayName]]
    def cardNames(reviewed: Reviewed, names: Map[PageId, DisplayName], slots: Int): Vector[String]
    def renderCards(options: Options, cards: CardOptions, reviewed: Reviewed,
        names: Map[PageId, DisplayName], assets: CardAssets): Rendered
    def writeList(options: Options, reviewed: Reviewed, stdout: String => Unit): Unit
    def writeTable(path: Path, report: Report, decisions: Vector[Decision],
        names: Map[PageId, DisplayName], options: Options): Unit
  ```
  and in `cards`:
  ```scala
  final case class RenderedSvg(look: Look, shape: Shape, svg: String)
  final case class Rendered(svgs: Vector[RenderedSvg], sheet: String, cut: Vector[String])
  object Cards:
    def render(list: Vector[Ranked], names: Vector[String], text: CardText, logos: Map[String, Logo],
        fonts: Map[Face, Array[Byte]], barWidth: Option[Int], slots: Int): Rendered
    def write(folder: Path, rendered: Rendered): Written   // no files for an empty list
  ```
- `Engine.run` is today's `Main.run` … `written`, with every `tell(…)` an `Event.Line` (the
  dump files as `Event.Counted`), the list to `stdout` when `options.out` is `None`, and the exit
  statuses replaced by `Outcome`s. Exceptions (`UsageError`, `PageviewsError`, `DumpError`,
  `IOException`, others) still propagate: `Main.guarded` keeps mapping them.
- `Main`: `Outcome.Done` → `ExitStatus.Ok`; `Unreadable` (its text told) and `Conflicts` → `Usage`;
  `Short` and `Incomplete` → `Failed`; every `Event` printed as `event.text` on the standard error.

- [ ] **Step 1: Write the failing tests.** `FakeSources` builds its `Report` with `Run` over the
  counts, views and `NoRedirectList` directory `RunSpec` uses (move them to the fake), names from a
  map, and `CardAssets` from `TestFonts` with no logos; it records which of its methods were called.
  `EngineSpec`, over a temporary folder:
  - "run a whole count in the command line's order": `options` with `review = None`, `reviewOut`,
    `out` and `cards` set; the events' texts are, in order: the fake's count lines, `redirects from
    {instant}`, `review table: {path}`, the lines of `Render.notes(…)` for that report, then
    `card: {file}` for the four SVGs and `cards.csv`; the list file equals `Render.list(…)`; the
    outcome is `Outcome.Done`.
  - "stop before counting when the review cannot be read": `run(options, Left("t.tsv: …"), …)` is
    `Outcome.Unreadable("t.tsv: …")` and the fake's `count` was not called.
  - "write nothing when two rows name one article": decisions with a row by page id and one by title
    alone for the same article → `Outcome.Conflicts(Vector(title))`, no list, no table, no cards.
  - "write nothing when the list is short": `Selection.Top(3)`, `spare = 0`, one article left out →
    `Outcome.Short(1)` and the line `list short by 1: raise --spare`.
  - "leave names and cards out when the lookup fails": the fake's `names` throws → the line
    `suggested names not looked up: …`, the table written without suggestions, `cards not written:
    no names to give them`, `Outcome.Incomplete`.
  - `CardsSpec`: `render` gives four SVGs (`Look.All` × `Shape.values`) and the sheet, and `write`
    of it gives the files `Cards.files(folder)`; an empty list renders nothing and writes nothing.
- [ ] **Step 2: Run** `sbt -J-Xmx6G "botsPopular/testOnly *EngineSpec *CardsSpec"`. Expected: FAIL to
  compile (`Engine`, `Sources`, `Cards.render` not found).
- [ ] **Step 3: Implement** `Engine`, `LiveSources` (built from `backend`, `UserAgent`,
  `Option[Credentials]`; it opens and closes the `ReadingSite` inside `count` as `Main.counted`
  does) and `Cards.render`/`write`; `Main` builds `Engine(LiveSources(…), event => tell(event.text))`
  and reads the review with `ReviewFiles.read` into the `Either`.
- [ ] **Step 4: Run** `sbt -J-Xmx6G botsPopular/test`. Expected: PASS, every existing spec included.
- [ ] **Step 5: Commit** `Popular bot: the run's sequence as an engine call over a Sources port`.

### Task 2: The option rules in the engine

**Files:**
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Options.scala`
- Test: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/OptionsChecksSpec.scala`;
  `OptionsSpec.scala` unchanged

**Interfaces:**
- Produces (package `bots.popular`):
  ```scala
  /** A setting a rule is about; each front end names it its own way. */
  enum Field:
    case Wiki, From, To, Top, MinViews, Spare, FlagBelow, FlagAbove, Connections, CardRows,
      BarWidth, ReviewIn, ReviewOut, Out, Cards

  /** A rule a value of [[Options]] breaks: the fields it is about, its text with their names. */
  final case class Problem(fields: Vector[Field], text: (Field => String) => String)

  object Options:
    val DefaultTop: Int = 50
    val DefaultSpare: Int = 50
    /** The rules `options` breaks, in the order below; none when it may run. */
    def problems(options: Options, today: LocalDate): Vector[Problem]
  ```
- The rules and their texts with the command line's names (`Field.Wiki` → `--wiki`, … `ReviewIn` →
  `--review`, `Cards` → the cards' files), each exactly today's message:
  `--wiki is a language code and a project, {language}.{project}`; `page views are counted from
  {DumpFile.Earliest}`; `the last day is before the first`; `the period must end before today,
  {today} (UTC); give --from and --to`; `--top is at least 1`; `--min-views is at least 1`;
  `--spare is at least 0`; `--top and --spare together are too many articles`; `--flag-mobile-below
  is a whole percent, 0 to 100` (and `-above`); `--flag-mobile-below is less than
  --flag-mobile-above`; `--connections is 1 to {Dumps.SiteConnections}: the dumps' site blocks
  more`; `--card-rows is 1 to 13: more would set the names too small`; `--card-rows is at most
  --top`; `--bar-width is at least 1`; the files-apart rule's text.
- Stays in decline (syntax a value of `Options` cannot hold): `--year` of four digits, a date that
  does not parse, `--format`'s values, `--bar-width and --card-rows need --cards`, `--spare goes
  with --top, not --min-views…`, help.
- `CommandLine`'s `command` (still `Options.parse` in this task) replaces its per-option
  `.validate` calls for those rules with one `.mapValidated` on the built `Options` that refuses
  with `problems(options, today).map(_.text(flagName))`.

- [ ] **Step 1: Write the failing test** `OptionsChecksSpec`: one case per rule, each giving the
  rule's `fields` and its text under `_.toString` names (`Problem(Vector(Field.Top), …).text(_.toString)
  shouldBe "Top is at least 1"`); a valid `Options` has no problems; two broken rules give two
  problems in the listed order.
- [ ] **Step 2: Run** `sbt -J-Xmx6G "botsPopular/testOnly *OptionsChecksSpec *OptionsSpec"`.
  Expected: `OptionsChecksSpec` fails to compile; `OptionsSpec` passed before the change.
- [ ] **Step 3: Implement** `Field`, `Problem`, `Options.problems`, and the decline side over them.
- [ ] **Step 4: Run** the same command. Expected: PASS, `OptionsSpec` unchanged.
- [ ] **Step 5: Commit** `Popular bot: the option rules in the engine, named by each front end`.

### Task 3: Three projects

**Files:**
- Move (`git mv`): `bots/popular/src` → `bots/popular/core/src`; then `Main.scala`, `MainSpec.scala`
  and the decline half of `Options.scala` (as `CommandLine.scala`, `Options.parse` becoming
  `CommandLine.parse`, `OptionsSpec` becoming `CommandLineSpec`) into
  `bots/popular/cli/src/{main,test}/scala/ua/org/wikimedia/mediawiki4s/bots/popular/cli/`;
  `bots/popular/ui/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/ui/package.scala`
  (a scaladoc'd package object or an empty `Ui` object, so the project compiles).
- Modify: `build.sbt` (`botsPopular`, `botsPopularUi`, `botsPopularCli`, `bots` aggregate),
  `.github/workflows/build.yml` (the fonts cache key's path, `botsPopularCli/assembly`, the jar's
  path), `bots/popular/README.md`, `bots/README.md`, `CLAUDE.md` (the `botsPopular` bullet and the
  build commands that name the jar).

**Interfaces:**
- `botsPopular` = `project.in(file("bots/popular/core"))`, on `botsCommon % "compile->compile;test->test"`,
  `dumps`, `pageviews`, `extWikibase`, `tablesCore`, `tablesCsv`, FontBox 3.0.8; no `mainClass`, no
  assembly settings; name `mediawiki4s-bots-popular`.
- `botsPopularUi` = `project.in(file("bots/popular/ui"))`, on `botsPopular % "compile->compile;test->test"`;
  name `mediawiki4s-bots-popular-ui`.
- `botsPopularCli` = `project.in(file("bots/popular/cli"))`, on `botsPopular %
  "compile->compile;test->test"`, `botsPopularUi`, `cli`; `Compile / mainClass :=
  Some("ua.org.wikimedia.mediawiki4s.bots.popular.cli.Main")`, `run / fork := true`, and today's
  assembly settings; the jar `bots/popular/cli/target/mediawiki4s-popular.jar`; name
  `mediawiki4s-bots-popular-cli`.
- All three: `compatNotPublished`, `integrationSettings`, `styleChecks`, `botsChecks`,
  `publish / skip := true`, scalatest in `Test`.
- Engine members that `Main` or `CommandLine` use and that are `private[popular]` stay reachable:
  `bots.popular.cli` is inside `bots.popular`.

- [ ] **Step 1: Move and rewire** as above; `git status` shows renames, not deletions and additions.
- [ ] **Step 2: Run** `sbt -J-Xmx6G botsPopular/test botsPopularUi/test botsPopularCli/test
  botsPopularCli/assembly` and `java -jar bots/popular/cli/target/mediawiki4s-popular.jar --help`.
  Expected: PASS with the same number of tests as `botsPopular/test` before the move; `--help`
  prints the usage and exits 0.
- [ ] **Step 3: Run** `sbt -J-Xmx6G scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check"`.
  Expected: PASS.
- [ ] **Step 4: Commit** `Popular bot: three projects, the engine, the UI and the command line`.

### Task 4: Pages as escaped HTML, and the pinned front-end files

**Files:**
- Create: `bots/popular/ui/src/main/scala/.../ui/Html.scala`, `Assets.scala`; resources
  `ui/assets/htmx.min.js`, `codex.style.css` (the npm packages' files, byte for byte), `page.css`,
  `NOTICE.md` (each file's package, version, address on the npm registry, SHA-256 and licence; Codex
  is GPL-2.0-or-later, which GPL-3.0-or-later takes)
- Test: `bots/popular/ui/src/test/scala/.../ui/HtmlSpec.scala`, `AssetsSpec.scala`, `Markup.scala`
  (a test helper: parses a page or fragment with the JDK's `DocumentBuilder` and finds elements by
  id)

**Interfaces:**
- Produces:
  ```scala
  /** Markup that is safe to put in a page as it is. */
  final class Html private[ui] (val text: String):  // equals and hashCode by text
  object Html:
    /** Text as markup: `&`, `<`, `>`, `"` and `'` written as references. */
    def escape(text: String): String
    /** Markup made by the bot itself (the cards' SVG), put in as it is. */
    private[ui] def trusted(markup: String): Html
    def join(parts: Iterable[Html]): Html
  type HtmlPart = Html | String | Int | Long | Iterable[Html]
  extension (context: StringContext) def html(parts: HtmlPart*): Html
  ```
  The markup the bot writes is well-formed XML (void elements closed, `<input … />`), so the specs
  parse it with the JDK.
- `Assets`: `final case class Pinned(file: String, version: String, sha256: String)`; `Assets.Htmx`,
  `Assets.Codex` with the Global Constraints' values; `Assets.bytes(pinned): Array[Byte]` reads the
  resource and throws `IllegalStateException` naming the file when its SHA-256 differs;
  `Assets.PageCss` (not pinned).

- [ ] **Step 1: Write the failing tests.** `HtmlSpec`: `html"<p>$title</p>"` with title
  `A & B <i>"q" 'r'</i>` gives `<p>A &amp; B &lt;i&gt;&quot;q&quot; &#39;r&#39;&lt;/i&gt;</p>`; an
  `Html` part is put in as it is; a `Vector[Html]` is joined; `Int` and `Long` as digits; a TAB and
  a newline in text stay as they are inside the text (escaping does not drop them). `AssetsSpec`:
  `Assets.bytes(Assets.Htmx)` and `(Assets.Codex)` hash to the pinned values; `NOTICE.md` names both
  versions and licences; a `Pinned` with a wrong hash is refused naming its file.
- [ ] **Step 2: Run** `sbt -J-Xmx6G "botsPopularUi/testOnly *HtmlSpec *AssetsSpec"`. Expected: FAIL
  to compile.
- [ ] **Step 3: Implement** `Html`, `Assets`; fetch the two files from the npm registry's tarballs
  of `htmx.org@4.0.2` and `@wikimedia/codex@2.9.0`, check their hashes, and run
  `python3 -I scripts/check-private-strings.py` over them before committing.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `Popular UI: escaped HTML, and the pinned htmx and Codex files`.

### Task 5: A guarded router on the JDK's server

**Files:**
- Create: `ui/Form.scala`, `ui/Http.scala`, `ui/Server.scala`
- Test: `ui/FormSpec.scala`, `ui/GuardSpec.scala`, `ui/ServerSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  object Form:
    /** The fields of an `application/x-www-form-urlencoded` body, in order; why it is not one. */
    def read(body: String): Either[String, Vector[(String, String)]]
  final case class Request(method: Method, path: Vector[String], host: Option[String],
      fields: Vector[(String, String)]):
    /** The first value of the field `name`, as sent (not trimmed). */
    def field(name: String): Option[String]
  enum Method:
    case Get, Post
  final case class Response(status: Int, contentType: String, body: Array[Byte])
  object Response:
    def page(status: Int, html: Html): Response        // text/html; charset=utf-8
    def asset(contentType: String, bytes: Array[Byte]): Response
    def refused(status: Int, text: String): Response  // text/plain
  trait Routes:
    /** The answer to a request whose token and host are checked; `path` without the token. */
    def apply(request: Request): Response
  final class Guard(token: String, port: Int, routes: Routes):
    /** 404 without the token, 421 for another `Host`, 405 for another method, else the routes. */
    def apply(method: String, rawPath: String, host: Option[String], body: String): Response
  final class Server private (http: com.sun.net.httpserver.HttpServer, val address: URI):
    def stop(): Unit
  object Server:
    /** Listens on 127.0.0.1 on a port the system picks, a virtual thread per request. */
    def start(routes: Int => Routes): Server   // the routes may need the port
    val MaxBody: Int = 1 << 20                  // a larger body is refused with 413
  ```
  The token: 32 hexadecimal digits from `SecureRandom`, made in `Server.start`; the address printed
  is `http://127.0.0.1:{port}/{token}/`. `Host` must be exactly `127.0.0.1:{port}`.
- `Form.read`: `+` is a space, `%XX` UTF-8, a malformed escape or invalid UTF-8 refused.

- [ ] **Step 1: Write the failing tests.** `FormSpec`: `a=1&b=x+y&c=%C3%A9` gives
  `Vector(a→1, b→"x y", c→"é")`; `a=%E` and `a=%FF` are refused; an empty body is no fields.
  `GuardSpec` (no socket): no token → 404; a wrong token → 404; `Host: evil.example:{port}` → 421;
  `GET` on a route the routes answer only for `POST` → 405; the right token and host reach the
  routes with the path after the token. `ServerSpec` (one loopback round trip): `GET
  {address}` → 200 `text/html`; the same path without the token → 404; a request sent on a plain
  `Socket` with `Host: evil.example` → 421; a body over `MaxBody` → 413; `stop()` frees the port.
- [ ] **Step 2: Run** `sbt -J-Xmx6G "botsPopularUi/testOnly *FormSpec *GuardSpec *ServerSpec"`.
  Expected: FAIL to compile.
- [ ] **Step 3: Implement** `Form`, `Http`'s types and `Guard`, `Server`.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `Popular UI: a guarded router on the JDK's HTTP server`.

### Task 6: The run as a value, the form and the count

**Files:**
- Create: `ui/Workspace.scala`, `ui/RunForm.scala`, `ui/Pages.scala` (the page, the form and progress
  fragments), `ui/Handlers.scala` (`GET /`, `POST /count`, `GET /progress`, the assets)
- Test: `ui/RunFormSpec.scala`, `ui/WorkspaceSpec.scala`, `ui/CountPagesSpec.scala`

**Interfaces:**
- Consumes: `Engine`, `Event`, `Options.problems`, `Field`, `ReviewFiles.read`, `Html`, `Routes`.
- Produces:
  ```scala
  object RunForm:
    /** The `Options` of the form's fields, or the refusals by field (unknown field names ignored). */
    def options(fields: Vector[(String, String)], today: LocalDate, cache: Path):
        Either[Vector[(Field, String)], (Options, Path)]   // the options and the review table's path
    /** A field's label on the page. */
    def label(field: Field): String
  enum Stage:
    case Idle
    case Counting(done: Int, total: Int)
    case Failed(why: String)
    case Counted(run: Counted)
  final case class Counted(options: Options, reviewPath: Path, report: Report,
      decisions: Vector[Decision], names: Option[Map[PageId, DisplayName]])
  final class Workspace(engineFor: (Event => Unit) => Engine, start: (() => Unit) => Unit):
    def stage: Stage
    def lines: Vector[String]                  // the last `Workspace.LineLimit` (500) event texts
    /** Refused with a message while a count runs, or when the table cannot be read. */
    def count(options: Options, reviewPath: Path): Either[String, Unit]
  ```
  `start` runs the count: `Thread.ofVirtual().start(…)` in `Ui`, synchronously in the specs (no
  sleeps). State is one `AtomicReference` of an immutable value; `count` moves `Idle`, `Failed` or
  `Counted` to `Counting` by `compareAndSet`, so a second one is refused with `a count is running`.
  The count reads the review table first (a path that names nothing, or an empty file: no
  decisions; unreadable or not a table: refused with `ReviewFiles`' text, nothing counted), then
  `engine.count`, then `engine.names` for every counted row. A failure becomes `Failed` with
  `SafeError.describe` (`PageviewsError`, `DumpError` and `UsageError` by their own message, as
  `Main.guarded` tells them).
- Form fields: `wiki`, `period` (`year` or `dates`), `year`, `from`, `to`, `selection` (`top` or
  `min-views`), `top`, `spare`, `min-views`, `all-traffic`, `card-rows`, `bar-width`, `flag-below`,
  `flag-above`, `connections`, `review`; a refusal is shown in the field's `cdx-field` validation
  message (`id="field-{name}"`). The count's `Options` has `out = None`, `reviewOut = None`,
  `cards = Some(CardOptions(Path.of(""), barWidth, cardRows))` (the folder is chosen at Write).
- Routes: `GET /` the page (five sections with ids `run`, `progress`, `review`, `cards`, `write`);
  `POST /count` → the progress fragment, or the form with its refusals (422); `GET /progress` →
  the progress fragment, which carries `hx-get` and `hx-trigger="every 1s"` only while `Counting`;
  `GET /assets/{htmx.min.js|codex.style.css|page.css}`.

- [ ] **Step 1: Write the failing tests.** `RunFormSpec`: a full form gives the `Options` the command
  line gives for `--wiki xx.wiki --year 2025 --top 10 --spare 5 --card-rows 5 --review t.tsv`;
  `top=0` gives `(Field.Top, "Top is at least 1")` under the page's labels; a year of three digits
  and a date that does not parse are refused by field. `WorkspaceSpec` (synchronous `start`, an
  engine over `FakeSources`): a count gives `Counted` with the report and names; a second `count`
  while the fake's count is held (a latch the test opens) is refused with `a count is running`; a
  failing count gives `Failed` with the error's description and a later `count` is accepted; a
  review path that names nothing gives no decisions; a file that is not a review table is refused
  and nothing is counted; `lines` keeps the last 500. `CountPagesSpec`: every page and fragment
  parses (`Markup`), the page has the five section ids, the progress fragment polls only while
  counting, and a refusal sits in `field-top`.
- [ ] **Step 2: Run** `sbt -J-Xmx6G "botsPopularUi/testOnly *RunFormSpec *WorkspaceSpec
  *CountPagesSpec"`. Expected: FAIL to compile.
- [ ] **Step 3: Implement** `RunForm`, `Workspace`, the page's frame and these fragments with
  Codex's classes, and these routes.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `Popular UI: the run as a value, its form and the count's progress`.

### Task 7: The review and the card previews

**Files:**
- Modify: `ui/Workspace.scala`, `ui/Pages.scala`, `ui/Handlers.scala`
- Test: `ui/ReviewPagesSpec.scala`

**Interfaces:**
- Consumes: `Review.apply`, `Review.table`, `ReviewFiles.write`, `Engine.cardNames`,
  `Engine.renderCards`, `Sources.cardAssets` (once per `Workspace`, kept after the first success).
- Produces:
  ```scala
  // Workspace
  /** Sets the decision on one counted article and saves the table; refused while counting or
    * for a page id the count does not hold. */
  def decide(pageId: PageId, leaveOut: Option[String], cardName: Option[String]): Either[String, Counted]
  def reviewed: Option[Reviewed]
  def previews: Either[String, Rendered]
  ```
  An empty field is `None`. The table is written with `Review.table(counted rows, decisions,
  suggested names, flag)` and `ReviewTable.write` to the review path after each decision, never
  before the first.
- Routes: `POST /review/{pageId}` with `leave_out` and `card_name` → the row (`id="row-{pageId}"`,
  `hx-swap="outerHTML"`), with `hx-swap-oob` fragments for the summary (`id="summary"`: the lines of
  `Review.notes`, and `list short by {n}: raise spare` when short) and the cards (`id="cards"`: the
  four SVGs inline, through `Html.trusted`); conflicts are shown in the summary.
- The review table's rows: place, title, readers, mobile share, flag (a Codex inline SVG icon from
  `@wikimedia/codex-icons`, MIT, noted in `NOTICE.md`), `leave_out` and `card_name` inputs with
  `hx-post` on `change`.

- [ ] **Step 1: Write the failing tests** `ReviewPagesSpec` (a `Workspace` counted over
  `FakeSources`): leaving one article out gives a row with the value, a summary of the list one
  shorter from the spare rows, previews whose first name is the next article, and a TSV on disk
  equal to `ReviewTable.write(Review.table(…))` for the same decisions; a card name `A & <B>` with a
  TAB reaches the row escaped, the SVG as text, and the TSV as one cell; an unknown page id gives
  404 with `not in this count`; a decision while counting is refused; a review table with two rows
  for one article shows its title in the summary.
- [ ] **Step 2: Run** `sbt -J-Xmx6G "botsPopularUi/testOnly *ReviewPagesSpec"`. Expected: FAIL.
- [ ] **Step 3: Implement** `decide`, `reviewed`, `previews`, the fragments and the route.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `Popular UI: the review, saved as it is made, and the card previews`.

### Task 8: Writing the outputs

**Files:**
- Modify: `ui/Workspace.scala`, `ui/Pages.scala`, `ui/Handlers.scala`
- Test: `ui/WritePagesSpec.scala`, `ui/UiRunSpec.scala`

**Interfaces:**
- Produces: `Workspace.write(format: Format, list: Path, cards: Path, table: Path):
  Either[Vector[(Field, String)], Vector[String]]`: the counted `Options` with `out`, `reviewOut`
  and `cards`' folder set is checked with `Options.problems` (the files-apart rule shown at its
  fields), then `Engine.writeList`, `writeTable` and `Cards.write` of the previews; the lines say
  what each wrote. Refused while counting.
- Route: `POST /write` with `format`, `list`, `cards`, `table` → the write fragment (`id="write"`).
  The fields' defaults are `list-{period}.txt`, `cards-{period}` and the review table's path, where
  `{period}` is the year of a whole year, else `{from}-to-{to}`.

- [ ] **Step 1: Write the failing tests.** `WritePagesSpec`: the three files written, the lines
  naming them; the list file and the cards' folder at one path refused at both fields; a write while
  counting refused. `UiRunSpec`: a run driven only through `Guard` (form, count, two decisions,
  write) gives the same list, table and cards as `Engine.run` over the same `FakeSources`, options
  and decisions.
- [ ] **Step 2: Run** `sbt -J-Xmx6G "botsPopularUi/testOnly *WritePagesSpec *UiRunSpec"`. Expected:
  FAIL.
- [ ] **Step 3: Implement** `write`, the fragment and the route.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `Popular UI: the list, the cards and the table written where the person says`.

### Task 9: The `ui` command, the documents, the whole build

**Files:**
- Create: `ui/Ui.scala`
- Modify: `cli/CommandLine.scala`, `cli/Main.scala`, `bots/popular/README.md` (a section "The
  local UI"), `bots/README.md`, `CLAUDE.md` (the three projects in the `botsPopular` bullet, the UI,
  the commands), the UI design's status line (`Status: approved; built in …`)
- Test: `cli/CommandLineSpec.scala`, `ui/UiSpec.scala`

**Interfaces:**
- `CommandLine.parse` gives `Either[Stop, Command]` where `enum Command: case Count(options:
  Options); case Ui`; `popular ui` takes no option (`--help` gives its usage), every other line
  parses as today.
- `Ui.start(sources: Sources, today: () => LocalDate, cache: Path, tell: String => Unit): Server`
  prints `popular ui: http://127.0.0.1:{port}/{token}/` and opens it with `java.awt.Desktop` when
  `Desktop.isDesktopSupported` and the browse action is, else only prints; `Main` waits until the
  JVM is stopped (Ctrl-C).

- [ ] **Step 1: Write the failing tests.** `CommandLineSpec`: `ui` gives `Command.Ui`; `ui --top 5`
  is refused; the existing cases give `Command.Count(…)`. `UiSpec`: `Ui.start` over `FakeSources`
  answers the printed address with the page, and the printed line has the token.
- [ ] **Step 2: Run** `sbt -J-Xmx6G "botsPopularCli/testOnly *CommandLineSpec"
  "botsPopularUi/testOnly *UiSpec"`. Expected: FAIL.
- [ ] **Step 3: Implement** `Ui`, the command and the documents.
- [ ] **Step 4: Run** the whole build: `sbt -J-Xmx6G scalafmtCheckAll scalafmtSbtCheck Test/compile
  "scalafixAll --check" test compatCheck botsPopularCli/assembly`, then `java -jar
  bots/popular/cli/target/mediawiki4s-popular.jar --help`. Expected: PASS, zero failures; the help
  names `ui`.
- [ ] **Step 5: Commit** `Popular UI: the ui command and its documents`; push the branch and open the
  pull request "Popular bot: a local UI over an engine split from the command line". Do not merge
  without the owner's explicit approval.
