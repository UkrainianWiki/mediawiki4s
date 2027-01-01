# Popular bot: the native executable. Implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task by task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The popular bot builds as one native executable that needs no Java, on five targets, and
CI runs each one through a count, the cards and the UI without the network. `popular ui` gains what
the desktop app needs of it: `--no-browser`, and an end when its stdin closes.

**Architecture:** AWT leaves the bot (the browser is opened by the system's own command), so the
image is one file. An offline stand-in for the Wikimedia sites, a loopback proxy with a throwaway
certificate in the test sources, answers whole runs of the bot as a separate process, whichever way
it is started: from classes in `sbt test`, as the jar under the tracing agent to record the
reachability metadata, and as the native executable, whose files must be the jar's byte for byte.
No code of the check is in the bot.

**Tech Stack:** Scala 3.9, decline, Liberica Native Image Kit 25.0.5.1, sbt-assembly, the JDK's
`HttpsServer` and `keytool`, GitHub Actions with `graalvm/setup-graalvm`.

**Spec:** `docs/superpowers/specs/2026-12-22-popular-desktop-design.md` (approved), section "4. The
native executable", and the two additions of its section 2.

## What a probe showed (2026-12-25, Linux x64)

- The kit builds main's jar in 86 s with a peak of 3.6 GB: an executable of 84 MB with every locale.
- `java.awt.Desktop`, which the UI opens the browser with, puts eight libraries (AWT, FreeType and
  shims) beside the executable. So the browser is opened without AWT (Task 1).
- Without metadata `--help` works and `popular ui` stops with an `IllegalStateException`.
- Scala's lazy values make Java 25 print four `sun.misc.Unsafe` warnings at each start. The
  executable must print none (Task 3).

## Global Constraints

- "Built with Liberica Native Image Kit 25.0.5.1". "It compiles the bot's Java 21 class files as
  they are."
- "The reachability metadata is generated, not written: a script runs the jar under the tracing
  agent over a count, the cards, the review table and the UI"; "it is committed, and run again when
  a dependency changes". Its folder, after the bot's split into three projects, is
  `bots/popular/cli/src/main/resources/META-INF/native-image/ua.org.wikimedia/popular/`.
- "Every locale is included (`-H:+IncludeAllLocales`)".
- "CI builds the executable on one runner per target (Linux x64 and arm64, Windows x64, macOS arm64
  and, while GitHub offers one, an Intel macOS runner) and runs it: `--help`, and a run that needs no
  network".
- A sbt task builds it locally, "finding the kit through `GRAALVM_HOME`".
- `popular ui --no-browser` "prints the page's address (with its token) on its own line on stdout
  and opens no browser, and the server stops when its stdin closes".
- The command line is otherwise unchanged; the jar keeps working on Java 21.
- House rules: direct style, bindings, named constants, no tuple accessors, no default arguments,
  fatal warnings, scalafmt, `scalafixAll --check`; neutral test data (`ExampleUser`, `example.org`,
  made-up titles); no local path or name in any file, the recorded metadata included.

## Decisions the design leaves open

- **The offline run is a proxy, not a cache folder.** Every count asks the wiki's API, so a cache
  folder alone cannot make a run offline. sttp reads `https.proxyHost` and `https.proxyPort`, and a
  native executable takes `-D` settings when it starts, so the check needs nothing in the bot.
- **The stdin rule holds only with `--no-browser`.** A plain `popular ui` started with its stdin
  closed or at `/dev/null` (a service, `nohup`) must keep serving.
- **`-march=compatibility`**, so the executable starts on any 64-bit machine of its target.
- **The jar is built once**, on Linux with Java 21, and every target compiles that jar: the same
  classes everywhere, and no source checked out with Windows line ends.

## Review Focus

1. `popular ui` without `--no-browser` and with stdin at its end keeps serving (Task 1).
2. An address with shell metacharacters never reaches a shell, and a missing `xdg-open` is one line,
   not a failure (Task 1).
3. The proxy refuses an address it has no answer for, and the check fails naming it, so a request
   is never silently answered with nothing or sent to the real site (Task 2).
4. A native run whose text differs only in locale data (a date or number in English instead of
   Ukrainian) fails the check (Task 2 compares files byte for byte; the wiki is `uk.wikipedia`).
5. The executable closed by its parent while a count runs ends within a few seconds (Task 2's UI
   scenario closes stdin right after starting a count).

## File Structure

- `bots/popular/ui/src/main/.../ui/Browser.scala`: opens an address with the system's command.
- `bots/popular/ui/src/main/.../ui/Ui.scala`: loses AWT.
- `bots/popular/cli/src/main/.../cli/{CommandLine,Main}.scala`: `--no-browser` and stdin.
- `bots/popular/cli/src/test/.../cli/offline/`: `OfflineSites` (what the sites answer),
  `OfflineProxy` (the TLS proxy), `Program` (how the bot is started), `Scenarios` (the runs),
  `NativeCheck` (main: the executable against the jar), `NativeTrace` (main: the metadata),
  `OfflineRunSpec` (the scenarios from classes, in `sbt test`).
- `build.sbt`: `nativeImage`, `nativeTrace` and the check's jar in `botsPopularCli`.
- `.github/workflows/native.yml`: the five targets.

---

### Task 1: The UI without AWT, and `--no-browser`

**Files:**
- Create: `ui/Browser.scala`; Test: `ui/BrowserSpec.scala`
- Modify: `ui/Ui.scala`, `ui/UiSpec.scala`, `cli/CommandLine.scala`, `cli/Main.scala` and their specs

**Interfaces:**
- Produces: `Browser.command(osName: String, address: URI): Vector[String]`;
  `Browser.open(tell: String => Unit): URI => Unit`; `Invocation.Ui(browser: Boolean)`;
  `Main.untilClosed(in: InputStream): Unit`.

- [ ] **Step 1: Write the failing tests.** `BrowserSpec`: `command("Linux", a)` is
  `Vector("xdg-open", a)`, `command("Mac OS X", a)` is `Vector("open", a)`, `command("Windows 11", a)`
  is `Vector("rundll32", "url.dll,FileProtocolHandler", a)` (no shell in any). `UiSpec`'s
  `guardedBrowse` case moves there: an `IOException` of a missing command is told as `the browser
  could not be opened (IOException): open the address`. `CommandLineSpec`: `ui` gives
  `Invocation.Ui(browser = true)`, `ui --no-browser` gives `Ui(browser = false)`, and `--no-browser`
  without `ui` is refused. `MainSpec`: `untilClosed` returns at the end of a stream after reading
  what came before it.
- [ ] **Step 2: Run** `botsPopularUi/testOnly *BrowserSpec` and `botsPopularCli/testOnly
  *CommandLineSpec *MainSpec`. Expected: they do not compile.
- [ ] **Step 3: Implement.** The command's output is discarded and it is not waited for. With
  `--no-browser` the address line goes to stdout and flushes, the other lines stay on stderr, and
  `serve` returns `Some(ExitStatus.Ok)` when stdin ends; without it nothing reads stdin.
- [ ] **Step 4: Run** the same. Expected: PASS. `grep -rn java.awt bots/popular/*/src/main` finds
  nothing.
- [ ] **Step 5: Commit** `Popular UI: the browser without AWT, and --no-browser for the app`.

### Task 2: Whole runs without the network

**Files:** the `offline` package's `OfflineSites`, `OfflineProxy`, `Program`, `Scenarios`,
`OfflineRunSpec`; `build.sbt` (`botsPopularCli` takes `pageviews % "test->test"` for `DumpBytes`).

**Interfaces:**
- Produces: `OfflineProxy.using[A](fonts: Path)(use: OfflineProxy => A): A` with
  `settings: Vector[String]` (the `-D` arguments) and `unanswered: Vector[String]`;
  `Program(name: String, command: Vector[String] => Vector[String])`, which puts the settings where
  the program takes them; `Scenarios.run(program: Program, proxy: OfflineProxy, folder: Path):
  Outputs`, `Outputs(files: Map[String, Array[Byte]], problems: Vector[String])`.

- [ ] **Step 1: Write the failing test** `OfflineRunSpec`: the scenarios from the test's own class
  path (`java -cp`) have no problem and leave no request unanswered. The scenarios:
  1. `--help` exits with 0 and names `popular ui`.
  2. A day of `uk.wikipedia` with `--top 3 --spare 2 --review-out --out --cards --card-rows 3`: exit
     0; the list, the review table and the four cards are written, the first article the one the
     made-up dump gives the most views, a card holding the Ukrainian month's name.
  3. The same with `--review` leaving the first article out, `--format wiki`, and a dry
     `--publish-list --publish-cards`: exit 0, the diff and the description pages told, no write.
  4. `ui --no-browser`: the address on stdout; the page, htmx and the stylesheet answered with 200;
     a count posted and polled until the review shows; a decision posted and in the TSV; the files
     written; a second count started and stdin closed: exit 0 within 20 s.
- [ ] **Step 2: Run** `botsPopularCli/testOnly *OfflineRunSpec`. Expected: FAIL to compile.
- [ ] **Step 3: Implement.** `OfflineProxy` answers `CONNECT` by joining the socket to a loopback
  `HttpsServer` whose certificate `keytool` makes for the asked hosts in a temporary folder; the
  settings are `https.proxyHost`, `https.proxyPort` and `javax.net.ssl.trustStore*`. `OfflineSites`
  answers by host: the dump file (`DumpBytes.bzip2`, `HEAD` and ranges), the REST API's total, the
  action API of the wiki, Commons and Wikidata, the pinned fonts from `fonts`, and 404 for the
  database dumps, so redirects come from the API. Anything else is a 599 kept in `unanswered`.
- [ ] **Step 4: Run** the same. Expected: PASS.
- [ ] **Step 5: Commit** `Popular bot: whole runs against an offline stand-in for the sites`.

### Task 3: The metadata and the executable

**Files:** `offline/NativeTrace.scala`, `offline/NativeCheck.scala`, `build.sbt`, the metadata.

**Interfaces:**
- Produces: `sbt botsPopularCli/nativeTrace` (writes the metadata), `sbt botsPopularCli/nativeImage`
  (gives `bots/popular/cli/target/native/popular[.exe]`), `botsPopularCli/Test/assembly` (gives
  `bots/popular/cli/target/popular-native-check.jar`), and
  `java -jar popular-native-check.jar {executable} {jar} {fonts}`, which exits with 0 only when the
  executable had no problem, every file equals the jar's, stderr held no `WARNING`, and the
  executable's folder holds no other library.

- [ ] **Step 1: Write the check** (`NativeCheck`) and run it on an executable built without
  metadata. Expected: it fails, naming the UI scenario.
- [ ] **Step 2: Record the metadata** with `NativeTrace` (the agent of `GRAALVM_HOME`, one
  `config-merge-dir` for all scenarios). Read its diff for paths and names.
- [ ] **Step 3: Build and check again.** Expected: exit 0. Flags: `--no-fallback`,
  `-march=compatibility`, `-H:+IncludeAllLocales`, and what silences the `Unsafe` warnings.
  A missing `GRAALVM_HOME` fails the task with one line that says what to set.
- [ ] **Step 4: Run once for real**: one day of `uk.wikipedia` with cards, jar against executable;
  the files equal. Record the size and times in the design's measurements.
- [ ] **Step 5: Commit** `Popular bot: a native executable, its metadata and its check`.

### Task 4: CI on five targets

**Files:** Create `.github/workflows/native.yml`.

- [ ] **Step 1: Write it.** `jar` (Ubuntu, Temurin 21): both jars and the cached fonts as one
  artifact. `native`, a matrix over `ubuntu-22.04` (the oldest glibc offered), `ubuntu-22.04-arm`,
  `windows-2022`, `macos-15`, `macos-15-intel`: the kit by `graalvm/setup-graalvm` (pinned by
  commit), `native-image`, the check, the executable kept as an artifact for 7 days. On pull
  requests that touch the bot, what it depends on or the build, on pushes to main, and by hand. No
  secret; `contents: read`.
- [ ] **Step 2: Push the branch, open the pull request**, read every target's log. Expected: five
  green jobs.

### Task 5: Documents and the whole build

**Files:** `bots/popular/README.md`, `CLAUDE.md`, `CONTRIBUTING.md` ("CI"), the desktop design
(the measurements, AWT, the offline run, the metadata's folder).

- [ ] **Step 1: Write them**: how to build and run the executable, `--no-browser`, when to record
  the metadata again; known gaps: a code path the scenarios never take may lack metadata (the
  confirmed publication and the login are not run natively).
- [ ] **Step 2: Run** formatting, `Test/compile`, `scalafixAll --check`, `test`, `compatCheck` and
  the assembly. Expected: success.
- [ ] **Step 3: Commit** `Popular native: documents`.

## Left out on purpose

- Installers, the release and the Tauri app: the design's pull request 5.
- Signing in and publishing from the UI: its pull request 6.
