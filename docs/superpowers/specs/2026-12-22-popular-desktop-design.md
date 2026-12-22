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
- Anything in the repository that names a person or holds a contact; the app asks the person for
  their own contact (see "The User-Agent").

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

## The design, in four pull requests

### 1. Text measurement with FontBox

`FontMeasure` reads widths from the pinned TrueType files with Apache FontBox (pure Java, Apache-2.0,
no native code) instead of `java.awt.Font`: a text's width is the sum of its glyphs' advance widths
(`hmtx` through the `cmap`) scaled by the size over `unitsPerEm`, as AWT gives it without kerning,
which the bot does not ask for. The cards of the existing specs stay byte for byte what they are; if
a width differs from AWT's by rounding, the builder records which and by how much, and the owner
decides before the golden files change. `java.desktop` then leaves the bot's dependencies, which also
shrinks a later `jlink` image.

### 2. The local UI

As `2026-12-22-popular-ui-design.md` describes it, unchanged: the JDK's `HttpServer`, which the spike
showed works natively. Two additions for the app: `popular ui --no-browser` prints the page's address
(with its token) on its own line on stdout and opens no browser, and the server stops when its stdin
closes, so the app's window ends it.

### 3. The native executable

- Built with Liberica Native Image Kit 25.0.5.1 (BellSoft, free, GPLv2 with the Classpath
  Exception, the same as GraalVM CE): it is the one distribution that still builds for Intel Macs
  (GraalVM CE dropped them after 25.0.1, October 2025:
  https://github.com/graalvm/graalvm-ce-builds/releases; the kit's builds:
  https://bell-sw.com/liberica-native-image-kit/) and for Linux arm64, macOS and Windows x64.
  It compiles the bot's Java 21 class files as they are.
- The reachability metadata is generated, not written: a script runs the jar under the tracing agent
  over a count, the cards, the review table and the UI, and writes
  `bots/popular/src/main/resources/META-INF/native-image/ua.org.wikimedia/popular/`; it is committed,
  and run again when a dependency changes.
- Every locale is included (`-H:+IncludeAllLocales`), since the cards format dates and numbers in
  the wiki's language, whichever wiki it is.
- CI builds the executable on one runner per target (Linux x64 and arm64, Windows x64, macOS arm64
  and, while GitHub offers one, an Intel macOS runner) and runs it: `--help`, and a run that needs no
  network (a count from a cache folder checked into the test resources, the cards from it, and the
  UI's page fetched over loopback).
- A sbt task builds it locally (`botsPopular/nativeImage` or as the builder names it), finding the
  kit through `GRAALVM_HOME`.

### 4. The Tauri app

- A Tauri 2 project in `apps/popular-desktop/` (Rust, with no front end of its own beyond a page that
  says the bot is starting): the native executable is its sidecar (`externalBin`, named
  `popular-{target triple}`: https://v2.tauri.app/develop/sidecar/), started as `popular ui --no-browser`; the window loads the address the
  sidecar prints; closing the window closes the sidecar's stdin.
- Installers from CI, one job per target: `.deb`, `.rpm` and `.AppImage` for Linux, `.dmg` for macOS,
  `.msi` for Windows. Linux needs WebKitGTK 4.1 (Tauri 2's webview), which Ubuntu 22.04, Debian 12,
  Fedora and their kin ship.
- The app and the jar come from one release: the installers are attached to the bot's GitHub release
  by the release workflow, which the library's release process already guards; the builder proposes
  the tag and the workflow's change, and the owner approves them.

## The User-Agent

Wikimedia asks every client for a contact, and the bot refuses to start without one
(`MEDIAWIKI4S_USER_AGENT`). The app asks the person for their contact (an address or a user page) the
first time, keeps it in the app's settings folder on their computer, and passes it to the sidecar as
that variable. Nothing holds a contact in the repository or in the installers.

## Known gaps

- No Windows on ARM (no Native Image Kit for it).
- An Intel macOS build only while GitHub Actions offers an Intel runner.
- GraalVM's free editions follow monthly feature releases with no long-term patch line, and Oracle
  has stepped back from GraalVM for Java; if the kits stop, the fallback is approach 3.
- Unsigned installers warn on Windows and macOS.
- Reachability metadata that a code path never taken by the tracing run needs shows up only at run
  time: the CI run of the executable is what guards it.

## Calls made by the author, for the owner to check

- Liberica Native Image Kit rather than GraalVM CE, for the Intel Macs.
- Every locale included rather than Ukrainian and English only (a few MB more).
- The order: FontBox, the UI, the native executable, the app, each its own pull request.
- The app asks for the person's contact and keeps it locally.
- Unsigned installers and no auto-update at first.

## Left to the builder

- The FontBox code's shape and how widths are cached per font and size.
- The metadata script's form and where the tracing run's inputs live.
- The cache fixture for CI's offline run, kept small (one wiki's slice of one day, cut down).
- The sbt task's name and options; the Tauri project's Rust code, kept to starting, watching and
  stopping the sidecar and showing its page.
