# The popular bot's local UI

Date: 2026-12-22. Status: approved; built on the branch popular-ui. Builds on the review table
(`2026-12-22-popular-review-design.md`), which it reads and writes.

## Intent

The bot's run is a sequence a person goes through once a year or a month: choose the wiki and the
period, count, look at the list, decide what to leave out and how the cards name each article, look
at the cards, write the outputs. On the command line each decision is a file edited elsewhere and
another run. A page in the browser shows the numbers, the flags and the cards side by side, and
saves each decision into the review table as it is made.

## Goals

- `popular ui` starts a server on the person's own computer and opens the browser at it.
- The page covers the whole run: the options, the count with its progress, the review, the card
  previews, and writing the list, the cards and the table.
- The UI is a front end over the code the command line uses (`Run`, the review table, `Cards`), so
  the two cannot drift apart; the command line stays as it is.
- The review table on disk stays the record: the UI reads and writes the same TSV, and a spreadsheet
  can still edit it between sessions.

## Non-goals

- No hosting for several people now (the owner: "first locally"). Nothing in the design should make
  it harder later: a run is a value of its own, never global state.
- No login, no accounts, no record of who decided what beyond the table itself.
- No build step for the front end: no npm, no bundler, no JavaScript of the bot's own beyond
  htmx attributes.
- No distribution yet (postponed by the owner: "only ui command"). The UI is the `ui` command of the
  bot as it is built and run today, on an installed JDK.

## Postponed: a program people run without installing Java

Taken up by `2026-12-22-popular-desktop-design.md` (a Tauri app over a native image); the findings
below are kept as they were.

Recorded so the findings are not lost. The owner's goal for distribution is that a person runs the
bot without installing Java, not a fast start; for that, `jlink` (a runtime trimmed to the modules
`jdeps` finds, with `java.desktop`, `jdk.httpserver`, `java.net.http` and `java.xml`) and `jpackage`
(a launcher and an installer per system) fit, about 40 to 60 MB, built by one CI job per system,
unsigned unless the organisation takes signing certificates (SmartScreen and Gatekeeper warn on the
first start), and published through the library's release process rather than a workflow of its own.
A GraalVM native image is not needed for that goal: its risk is `java.awt.Font`, which the cards
measure with (AWT's native libraries and fontconfig at build and run time), and GraalVM Native Image
now ships through the Community Edition since Oracle detached GraalVM from Java SE after JDK 24
(https://blogs.oracle.com/java/post/detaching-graalvm-from-the-java-ecosystem-train).

## Approaches

Server:

1. **The JDK's `com.sun.net.httpserver`, chosen, and replaced by Jetty 12.1 on 2026-12-30.** In the
   JDK, no dependency; a thread per request, which fits the bot's direct style. It routes by path
   prefix and parses no forms; a small router and a reader of `application/x-www-form-urlencoded`
   are written once. But it reads and writes inside `synchronized`, so on Java 21 to 23 a virtual
   thread that waits for its client holds a carrier, and the bot's own virtual threads may stop with
   it; and it never lets a client go that stops in the middle of a request. Jetty's core, which the
   server of the wikitext API uses already, has a time limit for that (30 s) and works in the native
   executable. The router, the guard and the form reader stayed; a request still has a daemon thread
   of the system, since the sign-in waits inside `synchronized` itself.
2. **Latte http (`org.lattejava:http`), rejected.** No dependencies and virtual threads, but it
   requires Java 25 ("This library requires Java 25 or newer"), and the build is Java 21; version
   0.4.2 of 2026-12-21, two stars, and its README shows no routing, forms or streaming.
3. **Tapir on Netty (sync), rejected for now.** Typed endpoints in direct style on ox, but Netty
   and tapir for one person's local page. A hosted version may revisit it.

Pages:

1. **An `html"…"` interpolator, chosen (the author's call).** The page reads as HTML; every
   interpolated value is escaped, and only a value that is already `Html` is put in as it is. About
   forty lines in the bot, no dependency. The structure is not checked at compile time: the specs
   parse each page and fragment.
2. **Twirl,** templates in files of their own, compiled and typed, at the cost of an sbt plugin
   and a second language; Maven Central's newest is a milestone (2.1.0-M9).
3. **Scalatags,** concise but unreleased since April 2024; htmx attributes go through the untyped
   `attr`.
4. **StAX, as the SVG cards are written, rejected by the owner:** verbose and hard to read.

Look: **Wikimedia Codex, CSS-only** (asked by the owner). Codex's CSS-only components are its
Vue components' styles with suggested markup, used without JavaScript: "Most of the Vue components
have a corresponding CSS-only version. These components can be used without JavaScript"
(https://doc.wikimedia.org/codex/latest/components/overview.html), and "For CSS-only components,
you only need the stylesheet" (https://doc.wikimedia.org/codex/latest/using-codex/developing.html).
The page loads `dist/codex.style.css` of `@wikimedia/codex` 2.9.0 (2026-12-10), pinned by version
and SHA-256 (`e5bef377a6be29d5fc8fb6b61d8e73b3c36c9e47147ab9dc13824a95c76f49ed`) and kept in the bot's resources like
htmx; its classes cover what the page uses: `cdx-table` with `cdx-table__table` and
`cdx-table__table__cell--align-number`, `cdx-text-input`, `cdx-select`, `cdx-checkbox`, `cdx-field`
(label, help text, validation message), `cdx-button` (`--action-progressive`, `--weight-primary`),
`cdx-message` and `cdx-progress-bar`. Its licence is GPL-2.0-or-later, which the project's
GPL-3.0-or-later can take; the file keeps its header and the resource folder a note of its source
and licence. Icons are a Less mixin in CSS-only Codex, so the few the page needs (a flag) are
inline SVG from `@wikimedia/codex-icons` (MIT). The look matches the cards' Codex look.

Front end: **htmx 4** (4.0.0 of 2026-08-28; the newest 4.0.x when the plan is written), pinned by
version and SHA-256 like the cards' fonts, kept in the bot's resources and served by the bot; no CDN
at run time. Progress is polled (`hx-trigger="every 1s"` on the progress fragment), not pushed: SSE
is an extension in htmx 4, events sent to a background tab are lost unless replayed, and a run's
state is cheap to read.

## Three projects

The UI's pull request starts by splitting `botsPopular` into three sbt projects (the owner's call),
with no change in behaviour, before any page is written:

- `botsPopular` (`bots/popular/core`), the engine: counting, ranking, the review table, the list,
  the cards and, later, publishing; the run's sequence that `Main` holds today moves here as a call
  both front ends make, giving typed results and its lines through a sink the caller passes. The
  run's settings (`Options`, which `Run` takes) and their checks are the engine's too, so both
  front ends build the same value and refuse by the same rules. No `Main`, no reading of arguments,
  no printing to a console, no server.
- `botsPopularUi` (`bots/popular/ui`), on the engine: the server, the router, the pages, and the
  htmx and Codex files it serves.
- `botsPopularCli` (`bots/popular/cli`), on both: the reading of the command line into the engine's
  `Options` (decline) and `Main`, whose `ui` command starts the server; it builds the one jar
  (`mediawiki4s-popular.jar`) and later the one native executable.

The compiler then holds the boundaries: the engine cannot reach a front end, and the UI reaches the
run only through the engine. A hosted UI later reuses the engine and the UI unchanged.

## The page

```
┌ Popular articles ───────────────────────────────────────────────────────────────┐
│ 1 Run       wiki [uk.wikipedia]  period [year 2026 ▾] or [from …] [to …]         │
│             top [50]  spare [50]  card rows [10]  flag below [5]% above [95]%    │
│             review table [review-2026.tsv]                         [Count]       │
│ 2 Progress  counted pageviews-202601-user.bz2 … 11 of 30 files  ▓▓▓▓░░░          │
│             check: dumps 580 072 367, REST API 580 129 125, under 1% apart       │
│ 3 Review    the table: place, title, views, mobile, flag, leave out, card name   │
│ 4 Cards     the four previews, redrawn after each edit                           │
│ 5 Write     folder [/home/…] [Browse…]  list-uk.wikipedia-2026.txt [Download] …  │
└──────────────────────────────────────────────────────────────────────────────────┘
```

1. **Run:** the command line's options as a form, checked by the same rules (`Options`): a refusal
   shows next to its field. The review table is a path on disk; an empty or missing file starts a
   new table.
   Amended 2026-12-25: the wiki is a language, found by its code or name, and a project; the
   current year is counted up to yesterday; only the fields that the period and the kind of list
   take are shown, those seldom changed are under "More settings", and a help button explains a
   field; an empty review path is `review-{wiki}.tsv` in the folder the bot was started in, and the
   field is under "More settings", since the Review step is where decisions are made. The steps are
   tabs (radio buttons and CSS, no script). The cards' rows and, for `cards.csv`
   alone, the bar width are set in the Cards step (`POST cards`) and the mobile limits in the Review
   step (`POST flags`), both on an ended count and applied shortly after the typing stops.
   The answer replaces the cards or the table, never the form, so that nothing typed meanwhile is
   lost.
2. **Progress:** the step the count is at (`Phase`, five in all), a bar with its percent (a moving
   bar where nobody knows how much there is), the time so far and about how long the step still
   takes, by its own pace (`Ongoing`; a month kept from an earlier count says nothing of the pace),
   and the run's lines as the command line prints them. `Stop` (`POST count/stop`) interrupts the
   count, which then ends as stopped, not as failed. A count runs on a thread of its own; closing the
   tab does not stop it, and the page shows where it is when opened again. One count at a time: the
   button `Count` is off while one runs, and a second count from another tab is refused with a
   message, and so is a `Count` while a decision or a write is being saved, so a count never reads
   the table without a decision made.
3. **Review:** one row per article of the table, with a box to leave it out, ticked from the start
   where the mobile limits flag the article and nobody decided, an optional reason and a card name
   (amended 2026-12-26; before, a reason alone left an article out). A change of any of them is sent at
   once (`hx-post`, on `change`), applied to the run's table, saved to the table's file and answered
   with the list's summary (`list: 48 of 50 …`, or `list short by 3: raise Extra articles and count again`) and the card
   previews; nothing is swapped into the row or the cards' settings, where the person may be typing.
4. **Cards:** the four SVGs inline, as `CardSvg.render` draws them for the list's first card rows,
   the fonts and logos loaded once per server.
5. **Write:** the list, the cards and the sheet, and, when a path is given, a copy of the table, each
   to a path the person gives (a folder gets the file inside it), with what each wrote and any
   refusal (`--out` among the cards' files) shown in place. One that fails does not stop the others.
   Amended 2026-12-26: they go into one folder (`WriteFiles` names them by wiki and period), typed or
   chosen among the folders that the page lists (`POST write/folders`, `POST write/folder`, `Folders`),
   since a browser tells no page the path of a folder picked in the system's dialog; a folder that is
   not there is refused, never made. Each file is a download too (`GET download/…`, `Downloads`), made
   when asked for. A list that the review holds back is told in the step at once.

## Safety

- The server listens on `127.0.0.1` only, on a port the system picks, and prints its address.
- Every address carries a random token made at start (`/{token}/…`); a request without it, or with
  a `Host` header that is not the server's own address, is refused, so another program or a web page
  in the same browser cannot drive it (cross-site requests, DNS rebinding).
- Forms post; nothing that changes state is a GET.
- Paths the person types are used as typed, as the command line uses its options; the page writes
  only where it is told.

## Testing

- The router, the token and `Host` checks, the form reader and each handler are tested without a
  socket where they can be, and once over the loopback with the server itself.
- Each page and fragment is parsed as HTML (well-formed, the ids htmx targets present), and a title
  holding `&`, `<` and quotes reaches the page escaped.
- A run driven through the handlers with the fakes the bot's specs already use (`PageDirectory`,
  `ViewSource`, the counts) gives the table, the list and the cards the command line gives for the
  same inputs.

## Calls made by the author, for the owner to check

- The `html"…"` interpolator for pages (the owner rejected StAX; the alternatives are above).
- Codex's stylesheet served from the bot, pinned, rather than from a CDN; icons as inline SVG.
- Progress by polling rather than SSE.
- One count at a time per server.
- The UI comes in a pull request after the review table's, which it builds on.

## Left to the builder

- The router's shape and the handlers' names; the page's own CSS, kept to layout (the grid of
  the five steps) beside Codex's stylesheet, with Codex's classes for every component.
- How the run's lines reach the page (a bounded buffer the run writes to and the poll reads).
- Opening the browser (`java.awt.Desktop` when supported, else only the printed address).
