# The popular bot as a desktop app without Java

Date: 2026-12-22. Status: draft for the owner. Builds on the review table
(`2026-12-22-popular-review-design.md`) and the local UI (`2026-12-22-popular-ui-design.md`), whose
"Postponed" section this design takes up.

## Intent

The owner's goal: "a program people run without installing Java", as a desktop app ("tauri app
without jvm"). A person at an affiliate or a campaign downloads an installer for their system, opens
the app, and goes through the run the local UI describes (options, count, review, cards, outputs);
nothing asks them to install a JDK or to type a command.

The bot stays one program: the app runs the same code as the command line, compiled ahead of time by
GraalVM Native Image, inside a Tauri 2 window. The jar and `java -jar` keep working for those who
have Java.

## Goals

- Installers for Linux (x64, arm64), macOS (Apple silicon, Intel) and Windows (x64), built by CI.
- The app is a Tauri 2 window over the local UI: Tauri starts the bot's native executable as its
  sidecar (`popular ui`), and the window shows the page it serves on loopback.
- The native executable is the bot as it is, with nothing rewritten for it but the cards' text
  measurement (AWT is replaced by FontBox, which the jar uses too).
- The command line is unchanged; the native executable is also a command-line program.
- The list and the cards can be published (the owner: "list and cards"): the list saved to a wiki
  page, the cards uploaded to Commons, from the command line with a bot password and from the app
  with an optional Wikimedia sign-in. Nothing is sent before the person has seen what will be.

## Non-goals

- No signing or notarisation at first: Windows SmartScreen and macOS Gatekeeper warn on the first
  start, and the guide says how to get past them. Signing comes when outside users appear, with the
  organisation's certificates (an Apple Developer ID, a Windows code-signing service).
- No auto-update at first; the app names its version, and a new one is downloaded by hand.
- No Windows on ARM: no Native Image Kit is built for it (a Windows ARM machine runs the x64
  installer through emulation, or the jar).
- No app stores, no Flatpak or Snap.

## Anti-goals

- A second implementation of the bot (in Scala.js, Rust or anything else): the app would drift from
  the command line.
- Anything in the repository that names a person or holds a contact (see "The User-Agent").
- A write the person did not see first: every publication is shown as a preview and sent only on
  their confirmation.

## Approaches considered

1. **Scala.js in the webview**, the library cross-built: the bot's direct style (blocking calls, ox,
   virtual threads) has no threads to run on in JavaScript, so the whole bot and `pageviews` would
   move onto `Future`; every downloaded byte crosses Tauri's IPC twice; the one JavaScript bzip2
   that starts at a block's bit offset is unmaintained. Rejected.
2. **Scala.js with the dump reading in Rust commands**: the same move onto `Future`, and the dump
   reader written twice, in Scala and in Rust. Rejected.
3. **Scala Native sidecar**: one executable, the direct style kept, but the library and ox cross-built
   to Native (ox's Native support is marked experimental, virtual threads on Native too), and
   commons-compress, `MessageDigest`, AWT and the JDK's HTTP server replaced (bzip2 and SHA-256
   through Rust or C libraries, a hand-written HTTP server), libcurl bundled on Windows. Kept as the
   fallback if GraalVM's future turns bad; the FontBox change carries over.
4. **GraalVM Native Image sidecar, chosen by the owner.** The JVM code compiled as it is.
5. Without a desktop shell: a `jpackage` app image (a trimmed JVM, about 50 MB) that opens the
   system browser. Simpler, but a JVM in the download and no app window; superseded by the owner's
   choice of Tauri.

## What the spike showed

A throwaway build of the bot's current jar (2026-12-22, GraalVM CE 25.6.5.1 on Linux x64, metadata
from one run under the tracing agent):

- Counting one day of uk.wikipedia from the dumps (range reads over TLS, bzip2 on virtual threads,
  the Wikidata and Commons calls): 19 s and 12 s of CPU natively against 20 s and 19 s on JDK 21;
  peak memory 0.29 GB against 1.1 GB. The list and the review table were byte for byte the JVM's.
- The cards failed natively: AWT's font manager looks for a Java home (`lib/fonts`), and the build
  put six AWT libraries beside the executable. With a Java home given they were written.
- The cards' dates and numbers came out in English: a native image holds only the locales it was
  built with. With Ukrainian included, all five card files were byte for byte the JVM's.
- The JDK's `HttpServer` answered a GET and a POST on loopback as a native image (14 MB).
- The build took 1 min 49 s with a peak of 2.7 GB, for a 37 MB executable.

## The design, in six pull requests

### 1. Text measurement with FontBox

`FontMeasure` reads widths from the pinned TrueType files with Apache FontBox (pure Java, Apache-2.0,
no native code) instead of `java.awt.Font`. AWT measured with kerning on, and the six fonts kern only
in their GPOS tables, which FontBox does not read, so `Kerning` reads the pair adjustments of the
`kern` feature itself: the lookups of the run's script (else `DFLT`), in order, the first subtable
that holds a pair winning, PairPos formats 1 and 2 (an extension unwrapped), marks skipped where a
lookup ignores them (GDEF class 3). `ScriptRuns` cuts a text into script runs as the JDK's
`sun.font.ScriptRun` does (a character of no script joins its run; a closing bracket or quote is read
in the script of its opening one, and when that is not the run's it starts the next run, its pair
closed; one kept in its run drops the opening bracket below its pair too, as the JDK's code does),
and no pair is kerned across two runs. `Shaping` draws what the JDK's shaper draws without a glyph of
the character's own: the default ignorables (passed over when a pair is looked for, and of no script)
and the format characters a font lacks with no width, and the spaces and hyphen a font lacks with the
space's or hyphen's glyph at HarfBuzz's width. The reference is the HarfBuzz the JDK bundles
(Temurin, on which CI runs the specs, and Oracle's, GraalVM's and Liberica's JDKs).
A width is the advances (`hmtx` through the `cmap`) and the kerning scaled in the
fixed-point steps of the JDK's FreeType scaler and HarfBuzz shaper (the size in 26.6, an advance in
16.16, a kerning value by the size in 16.16, the positions summed as `Float`s run by run): a plain
`units × size / unitsPerEm` was off by up to 0.02 px at the cards' fitted sizes and moved a card's
names by 0.01. The specs compare it with AWT on every pair of the Ukrainian and Latin letters, digits
and punctuation, on the cards' texts, brackets around a change of script and the invisible characters
and spaces between letters, at the em size and at the cards' sizes, and on every character of the
BMP alone, and find every width equal but those of the shaping left out (below); the cards of a run
are byte for byte main's. `java.desktop` then leaves the bot's main code,
which also shrinks a later `jlink` image.

### 2. The local UI

As `2026-12-22-popular-ui-design.md` describes it, unchanged: the JDK's `HttpServer`, which the spike
showed works natively (Jetty since 2026-12-30, which does too). Two additions for the app: `popular ui --no-browser` prints the page's address
(with its token) on its own line on stdout and opens no browser, and the server stops when its stdin
closes, so the app's window ends it. As built, the server heeds its stdin only with `--no-browser`: a
plain `popular ui` started as a service, its stdin at an end, keeps serving.

### 3. Publishing from the command line

- `--publish-list {page}` saves the list (the wikitable as `Render.list` writes it) to a page of the
  wiki it counted. A new page is created (`createonly`); an existing page is changed only between
  the markers `<!-- mediawiki4s-popular -->` and `<!-- /mediawiki4s-popular -->`, so the text a
  person wrote around the list stays, and a page without them is refused. The save is guarded by the
  revision it read (`wiki.pages.edit`), with a summary naming the bot and the period.
- `--publish-cards` uploads the cards to Commons (`wiki.pages.upload`), each under
  `{prefix} {look} {shape} {period}.svg` (the prefix an option, a default from the labels file), with
  a description page: `{{Information}}` (the description in the wiki's language from the labels
  file, the date, the source naming the bot and the list's page, the author the account), a licence
  (`--card-licence`, `Cc-by-sa-4.0` by default; the owner may pick another default), the trademark
  template for the Wikimedia logos the cards hold (each logo file credited), and a category
  (`--card-category`). A file that exists is refused unless `--replace-cards`, which uploads a new
  version; the wiki's upload warnings (a duplicate, a bad name) stop the upload and are shown.
- The published cards hold their text as outlines (glyph paths from the same fonts through FontBox),
  so Commons renders them as the bot drew them, whichever fonts Commons has; the cards written to
  the folder keep their text as text.
- Without `--confirm` a publication is a dry run: the bot prints the diff of the page and each file's
  name and description page and sends nothing (`WikiConfig.dryRun`, as `mwx` does). With it the
  writes go out paced as the library paces writes.
- The login is a bot password from `MEDIAWIKI4S_BOT_USER` and `MEDIAWIKI4S_BOT_PASSWORD`
  (`Credentials.fromEnv`, `Sites.paced`: one session, paced whatever the account's rights), with
  the grants to edit and create pages and to upload and replace files; one login for the wiki and
  one for Commons (`commons.wikimedia.org`).
- The bot is read-only no more: CLAUDE.md's entry and the bot's README say what it writes and when.

### 4. The native executable

- Built with Liberica Native Image Kit 25.0.5.1 (BellSoft, free, GPLv2 with the Classpath
  Exception, the same as GraalVM CE): it is the one distribution that still builds for Intel Macs
  (GraalVM CE dropped them after 25.0.1, October 2025:
  https://github.com/graalvm/graalvm-ce-builds/releases; the kit's builds:
  https://bell-sw.com/liberica-native-image-kit/) and for Linux arm64, macOS and Windows x64.
  It compiles the bot's Java 21 class files as they are.
- The reachability metadata is generated, not written: a script runs the jar under the tracing agent
  over a count, the cards, the review table and the UI, and writes
  `bots/popular/cli/src/main/resources/META-INF/native-image/ua.org.wikimedia/popular/`; it is committed,
  and run again when a dependency changes.
- Every locale is included (`-H:+IncludeAllLocales`), since the cards format dates and numbers in
  the wiki's language, whichever wiki it is.
- CI builds the executable on one runner per target (Linux x64 and arm64, Windows x64, macOS arm64
  and, while GitHub offers one, an Intel macOS runner) and runs it: `--help`, and runs that need no
  network. As built: every count asks the wiki's API, so a cache folder alone cannot serve one; a
  loopback proxy in the test sources stands in for the sites, the bot goes through a count with its
  cards, a reviewed one with a dry publication and the UI's page, and the executable's files must be
  the jar's byte for byte.
- A sbt task builds it locally (`botsPopularCli/nativeImage`), finding the kit through
  `GRAALVM_HOME`.
- As built, the UI opens the browser with the system's own command: `java.awt.Desktop` put eight
  libraries beside the executable. The executable of 2026-12-25 is 80 MB (Linux x64), every locale
  included; a day of uk.wikipedia (2026-12-20, with cards) gave the jar's files byte for byte.

#### Measurements, 2026-12-22

The year's list of uk.wikipedia (2026-01-01 to 2026-12-19, `--top 12 --spare 8 --cards`), its 30
files' counts already kept, so the run is counting (gzipped TSV), ranking (the wiki's API) and the
cards. One machine (Linux x64, 12 threads, 62 GB), one run at a time; every run's list and cards
were byte for byte the JVM's. "Before" is the bot with a `PageViews` object per page and a map for
the tally (at the peak 5.9 million pages, each a `PageViews`, a `Views` and a `String`: about 1 GB
of small objects alive); "after" holds the pages as a few dozen large arrays
(`pageviews.PageTable`).

| Build | GC | Wall before | Wall after | GC time after | Kernel time after |
|---|---|---|---|---|---|
| JVM (OpenJDK 21) | G1 | 24.4 s | 27.6 s * | 0.2 s (pauses; 1.7 s before) | 6.5 s |
| JVM (OpenJDK 21) | Serial | 37.4 s | 30.6 s | 5.2 s (15.8 s before) | 5.0 s |
| GraalVM CE 25.6.5.1 | Serial | 55–60 s | 39.2 s | 2.2 s (33.8 s before) | 14.5 s |
| Liberica NIK 25.0.5.1 | `--gc=parallel` | 52.5 s | 45.7 s | 1.4 s (25.7 s before) | 18.1 s |
| Oracle GraalVM 25.0.4 | `--gc=G1` | 27.3 s | 26.1 s | not reported | 2.6 s |

\* Another program was busy at the start of that run (load average 4.2).

- Before the change, the native images lost the time to the collector: the Serial collector
  walked those millions of live objects at each complete collection. After it, collection takes
  1–2 s in every image, and Community and Liberica are still slower than the JVM because of the
  time in the kernel: the Community image takes 10.4 million minor page faults against Oracle's
  1.3 million. A larger young generation (`-Xmn1g -Xms4g`) halved the collections and left the
  kernel time as it was; so did keeping up to 4 GB of freed heap (`-XX:MaxHeapFree`). The cause
  was the tally's merge, which allocated a new set of arrays of a few hundred MB per file, each
  mapped afresh and faulted in page by page; the faults' count followed the arrays allocated
  (below).
- Counting ends at 17 s with Oracle's G1 and at 29 s and 35 s with the other two; ranking (about
  9 s, the wiki's API) and the cards (about 1 s) cost the same in all.
- Oracle GraalVM's G1 is the fastest native build, and as fast as the JVM, but it is under the
  GraalVM Free Terms and Conditions, not an open-source licence, and its G1 is for Linux only
  (https://www.graalvm.org/latest/reference-manual/native-image/optimizations-and-performance/MemoryManagement/).
  The executable is 63 MB, against 36 MB (Community) and 50 MB (Liberica).
- Building the three images at once took 185–222 s each; Oracle's alone took 98 s.
- The benchmarks (`sbt "benchmarks/Jmh/run"`, JMH 1.37 on OpenJDK 21): a dump row by `indexOf` and
  `parseLong` 153 ± 7 ns against 211 ± 8 ns by `split`; a day of 400,000 pages merged into a
  tally of 1,000,000 in 42 ms; a day's table built from pages in no order in 120 ms; a tally of
  1,000,000 ranked in 144 ms.

#### The tally's arrays reused, 2026-12-22

The same list on the Community image (Serial), two runs of each step taken in turn, the machine
shared with another program (load average 3 to 7); every list and card was byte for byte the
reference's.

| Step | Wall | Kernel time | Minor faults | Collected | GC time |
|---|---|---|---|---|---|
| Before (a merge built row by row) | 45.8 / 40.7 s | 16.6 / 15.4 s | 10.44 M | 50 GB | 2.6 s |
| A merge into arrays of exactly its size | 33.8 / 32.0 s | 9.9 / 9.2 s | 6.02 M | 31 GB | 1.5 / 1.4 s |
| And the tally sums into two sets of arrays used in turn (`PageTable.Sum`) | 32.4 / 28.7 s | 8.5 / 6.7 s | 4.37 M | 25 GB | 1.4 / 1.1 s |
| And a counts file is read into arrays sized from its header | 25.3 / 30.7 s | 5.9 / 6.5 s | 3.55 M | 21 GB | 0.9 / 1.1 s |

- Arrays taken from the operating system ourselves (direct buffers, or the foreign memory API,
  which is not final on Java 21) would fault in the same way the first time each page is touched;
  what removed the faults is reusing arrays and sizing them, which the heap allows as well.
- The counting collector's map (`MapBenchmark`, a page about 1.44 rows as in a real month): Scala's
  map of pairs, the one in use, 277 ± 51 ns and 103 B a row; HPPC's `LongIntHashMap` with columns
  151 ± 10 ns and 68 B; fastutil 173 ± 14 ns; Eclipse Collections 189 ± 103 ns; Java's maps
  255–319 ns; a hand-written open-addressing index 170 ± 43 ns.
- Counted again from its kept lines, November 2025 of uk.wikipedia (4,760,391 lines, 2,294,502
  pages) takes 9.3 s with the map in use, 9.1 s once the title's comparison no longer builds a
  tuple, and 8.4 s with HPPC; the memory held is 584 MB and 568 MB, mostly the titles. HPPC would
  save about 8 s of processor time on a year counted for the first time and nothing on a year
  already counted, so the library keeps Scala's map and adds no dependency.

### 5. The Tauri app

- A Tauri 2 project in `apps/popular-desktop/` (Rust, with no front end of its own beyond a page that
  says the bot is starting): the native executable is its sidecar (`externalBin`, named
  `popular-{target triple}`: https://v2.tauri.app/develop/sidecar/), started as `popular ui --no-browser`; the window loads the address the
  sidecar prints; closing the window closes the sidecar's stdin.
  As built, the sidecar is named `mediawiki4s-popular-bot`, since the Linux packages put it in
  `/usr/bin`; Rust's own `Command` starts it, not Tauri's shell plugin, in the person's Documents
  folder; the window goes nowhere but its own page and the bot's address, and says so when the bot
  does not start or ends.
- Installers from CI, one job per target: `.deb`, `.rpm` and `.AppImage` for Linux, `.dmg` for macOS,
  `.msi` for Windows. Linux needs WebKitGTK 4.1 (Tauri 2's webview), which Ubuntu 22.04, Debian 12,
  Fedora and their kin ship.
- The app and the jar come from one release: the installers are attached to the bot's GitHub release
  by the release workflow, which the library's release process already guards; the builder proposes
  the tag and the workflow's change, and the owner approves them.

### 6. Signing in with a Wikimedia account

- The library gains the OAuth 2 authorisation-code flow with PKCE for a public client (no secret in
  an installer), closing the known gap "No OAuth 2 authorisation-code flow": the caller opens the
  authorisation address, receives the code on a loopback redirect and exchanges it for an access and
  a refresh token, which `Credentials.OAuth2` then carries; a refresh when the access token expires.
  Before this pull request the builder confirms that Wikimedia's OAuth 2 accepts a public client with
  PKCE (https://www.mediawiki.org/wiki/OAuth/For_Developers); if it does not, the sign-in is dropped
  and the app publishes with a bot password, as the command line does.
- A multi-user OAuth 2 consumer registered on Meta by the organisation's account, with the grants
  publishing needs (edit and create pages, upload and replace files) and the loopback redirect, and
  approved by Meta's OAuth administrators. The consumer's id is the app's, public; nothing secret is
  committed or shipped.
- In the app: a "Sign in with Wikimedia" button, optional. Signed in, the review page offers "Publish
  the list" and "Publish the cards", each showing the preview the command line prints, then sending
  on a second click. The refresh token is kept in the system's credential store (Tauri's), never in a
  file the bot writes; signing out removes it. Signed out, everything else works as before.
- The sign-in also raises the read limits of an established editor (2,000 requests a minute); a new
  account gets the 200 the User-Agent already has.

As built ([the plan](../plans/2026-12-25-popular-sign-in.md) has the reasons):

- Wikimedia's OAuth 2 takes a public client with PKCE, and a loopback redirect on any port when the
  registered one has the same path. The sign-in opens in the person's own browser, not in the window.
- The page itself signs in and publishes, so `popular ui` in a browser does too; only the app keeps
  the sign-in, through the crate `keyring`, since Tauri has no store of its own for the system's.
- The second click writes what the first showed: a review or an account changed in between is refused.
- The consumer is the owner's to register ([the values](../../../bots/popular/README.md#signing-in-and-publishing));
  until its id is in `WikimediaSignIn.ProjectClientId` the page has no button.

## The User-Agent

Wikimedia asks every client for a contact, and the bot refuses to start without one
(`MEDIAWIKI4S_USER_AGENT`). The app is the project's own program, so it names the project page as
its contact (`mediawiki4s-popular/{version} (https://github.com/UkrainianWiki/mediawiki4s)`), the
exception the snapshot crawler already has, which CLAUDE.md's privacy rules widen to the app in the
same pull request. A person's contact never goes in a file; one who wants their own on their runs
sets it in the app's settings or in `MEDIAWIKI4S_USER_AGENT`.

Wikimedia's rate limits (https://www.mediawiki.org/wiki/Wikimedia_APIs/Rate_limits, new in 2026)
give a client with a compliant User-Agent 200 requests a minute, the same as a new account, and an
established editor 2,000; the dumps are not under them. A run sends tens of API requests, so the
app needs no sign-in to read; `--all-traffic`, which asks the pageviews API once per redirect, is the
one part that may come near the limit. The library's retries are checked to wait as long as a 429's
`Retry-After` says, as the page asks.

## Known gaps

- No Windows on ARM (no Native Image Kit for it).
- An Intel macOS build only while GitHub Actions offers an Intel runner.
- GraalVM's free editions follow monthly feature releases with no long-term patch line, and Oracle
  has stepped back from GraalVM for Java; if the kits stop, the fallback is approach 3.
- Unsigned installers warn on Windows and macOS.
- A count that outlives its access token (4 hours, refreshed at the start when under 3 are left) fails.
- Meta's guidelines (https://meta.wikimedia.org/wiki/OAuth_app_guidelines) ask desktop apps to use
  OAuth 2 without "Client is confidential", but an older paragraph has each person register an
  owner-only consumer; the request for the project's consumer should name the first rule.
- The chart (the list as a `Data:` table on Commons drawn by the Chart extension) is not published;
  the owner chose the list and the cards.
- A bot password's grants are the operator's to choose; a password without the grants a publication
  needs is refused after the login and before the count, naming the right and its grant (amended
  in PR 3: the rights are checked first, and the cards wait for the list).
- Reachability metadata that a code path never taken by the tracing run needs shows up only at run
  time: the CI run of the executable is what guards it.
- No tablet or phone app: Tauri runs a sidecar only on the desktop, and a count of a year's dumps is
  too heavy for a phone. The way there is a hosted UI, a later design.
- The measurer does not follow the rest of shaping: a letter a font lacks that HarfBuzz decomposes
  into ones it has (Greek with tonos in Montserrat, `≠`), Thai, Lao and Khmer vowels, and the
  ligature characters `ﬁ` and `ﬂ` in Montserrat Bold measure otherwise than in the JDK;
  `FontMeasureSpec` lists them. A card's text in Ukrainian or English holds none of them.
- Nor does it follow what HarfBuzz does with a letter and a combining mark after it: it composes
  them into the font's precomposed glyph where there is one, which then kerns with its neighbour
  (`i` and U+0302 before `)` in Noto Sans), and Noto Sans Bold and Italic draw `і` and `ј` dotless
  before a mark (`ccmp`); the measurer keeps the letter and the mark apart, so such a pair measures
  otherwise than in the JDK when the next character kerns with it. Wikipedia's titles and
  Wikidata's labels are in NFC, where a mark follows a letter only when no precomposed letter
  exists (a stress mark on `і`); `FontMeasureSpec` pins one such case.
- A character's script is Java's (`Character.UnicodeScript`), where the JDK cuts its runs by its
  own older table (`sun.font.ScriptRunData`, from ICU): the two disagree on some 650 ranges, among
  them the Cyrillic Supplement (U+0510–052F), Latin U+0234–024F and the micro sign, which one gives a
  script and the other none. Beside such a character a pair may be kerned otherwise than in the JDK;
  the default ignorables, where the difference showed, have no script here as there.
- A JDK built on a Linux distribution's own HarfBuzz (Ubuntu's OpenJDK) lets the Mongolian
  variation selectors and the tag characters stop a pair, where the bundled HarfBuzz passes over
  them; the measurer follows the bundled one, and the specs compare those characters with it only.
- The widths follow the JDK's own rounding as JDK 21 and 25 do it; a JDK that changed its scaler's
  or shaper's fixed-point steps would lay a card out differently from this measurer by a hundredth of
  a pixel, which only a comparison like the specs' would show.

## Calls made by the author, for the owner to check

- Liberica Native Image Kit rather than GraalVM CE, for the Intel Macs.
- Every locale included rather than Ukrainian and English only (a few MB more).
- The order: FontBox, the UI, publishing from the command line, the native executable, the app, the
  sign-in, each its own pull request.
- The project page as the app's contact, widening the crawler's exception in CLAUDE.md.
- The list between markers on an existing page; a page without them refused.
- The cards' file names, `Cc-by-sa-4.0` as the default licence, and their text as outlines on Commons.
- Publishing as a dry run unless `--confirm`, and a second click in the app.
- The refresh token in the system's credential store.
- Unsigned installers and no auto-update at first.

## Left to the builder

- The FontBox code's shape and how widths are cached per font and size.
- The metadata script's form and where the tracing run's inputs live.
- The cache fixture for CI's offline run, kept small (one wiki's slice of one day, cut down).
- The sbt task's name and options; the Tauri project's Rust code, kept to starting, watching and
  stopping the sidecar and showing its page.
