# bots/popular

The popular-articles bot: the most read articles of a wiki over a period, as a list, a review table and cards, published when asked. [Its README](README.md) is for the person who runs it: the options, how the views are counted, publishing and its rights, the known gaps. The scaladoc of a class has its details. Read both before a change.

## The projects

- `botsPopular` (`core/`): the engine, with no `Main`, argument reading or console. On `botsCommon`, `dumps`, `pageviews`, `ext-wikibase` and the `tables` modules.
- `botsPopularUi` (`ui/`): the page of `popular ui`, on the engine and `botsUi`.
- `botsPopularCli` (`cli/`): `CommandLine` and `Main`, the one main class, on both and `cli`.
- [`apps/popular-desktop`](../../apps/popular-desktop/CLAUDE.md) shows the page in a window, over the native executable.

## How a count goes

`Engine.run` is the command line's whole run; the page calls the same steps one at a time (`Workspace`, `Publisher`):

1. `LiveSources` reads the page views and the redirect tables from one `DumpSource`; `Tally` sums the views.
2. `Ranker` joins redirects to today's articles through the port `PageDirectory`: `CachedDirectory` (kept for a day) over `DumpedRedirects` (the newest dump and the changes since) over `WikiPageDirectory` (the API).
3. `review` applies a person's decisions, `Render` writes the list and the notes.
4. `cards` draws the SVGs: `CardText`, `CardSvg`, `FontMeasure`; `Glyphs` for the published ones.
5. `publish` saves the list and uploads the cards through the port `Publishing` (`LivePublishing`).

## Rules

Publishing:

- The bot writes to a wiki only with `--publish-list` or `--publish-cards` and `--confirm`. Without `--confirm` it is a dry run on `WikiConfig.dryRun`.
- The page publishes through the same `Engine` calls, and only what a preview showed: the very same count and account, once.
- `LivePublishing.open` refuses `--confirm` without credentials, and an account that lacks a right: on the command line before the count, on the page at the preview and again at the write. Each is a `UsageError`, a right's with its name and its grant. A dry run without credentials reads anonymously.
- On the command line the list goes first, and in a confirmed run a list that was not saved uploads no card. The page publishes each alone; its cards link the list's page only when the same count's list was saved from it.
- A card that exists (without `--replace-cards`) or whose text the outlines cannot draw (`OutlineCheck`) uploads none; a warning or refusal of the wiki stops the rest.
- A failure whose outcome is not known is thrown, never told as a refusal; the page's line says that it is not known.
- Each write is in a `StopSignal` write window: a stop lets the one in flight finish and starts no other.
- The text around the list's markers is kept; a page without them is refused.

Counting:

- Only exact methods join views to articles, never an approximation. A log entry hidden from the reader is counted and told, never read.
- Nothing editorial is in the code. What a list leaves out and how a card names an article are a person's, in the review table. The page leaves a flagged article out until a person unticks it (`Review.prefilled`); the command line only flags it.
- Texts for a wiki or a card come from `i18n/{language}.json` (`Label`, `Labels`), with `qqq.json` for translators; a new language also goes in `Labels.Languages`.

The rest:

- The desktop app starts `ui --no-browser --sign-in-from-input`, reads the bare address from the first line of the standard output, then the lines of `Pipes`, and ends the bot by closing its input, killing it after 5 s (`PATIENCE` in `bot.rs`); so a write in flight has `Ui.WritePatience`, 4 s. Change these only together with the app: it is in Rust, so no compiler finds a break.
- The main code does not use `java.awt`: a native executable would need its libraries beside it.

## The page

A `Workspace` is the run of one server, never global state, with one count at a time; a `Publisher` has one publication at a time. `Handlers` has the routes, `Step` the six tabs. Markup is written only with `html"…"`, which escapes every value but an `Html`. htmx and Codex are kept in the resources, pinned in `Assets` and `assets/NOTICE.md`: no CDN, no build step.

## Tests and the native executable

- `cli.offline` starts the bot as a process against a stand-in for the sites. **A request the bot newly makes needs an answer in `OfflineSites`**, and a check in `Scenarios`: a new `prop` of a known page is left out without a word. In `Scenarios` the killed run stays last: the tracing agent lets no other start after it.
- `OfflineRunSpec` runs the scenarios from the classes, `NativeTrace` under the tracing agent, `NativeCheck` compares the executable with the jar byte for byte.
- `sbt botsPopularCli/nativeImage` needs `GRAALVM_HOME`, the kit [the README](README.md#the-native-executable) names. Its `reachability-metadata.json` is recorded by `sbt botsPopularCli/nativeTrace`, never edited, and recorded again when a dependency changes.
- CI's `Native` workflow checks three targets, and macOS only for a release's tag or by hand; the build job builds and starts the jar (`sbt botsPopularCli/assembly`).
- `FontMeasureSpec` compares widths with AWT's to the last bit, for every character of the BMP but the few it pins.
