# bots

The bots, and what they share. The operators' guide is [README.md](README.md). Nothing here is published, and nothing published depends on it.

The public domain lists bot (`public-domain/`) lists the authors whose works become free in a year ([CLAUDE.md](public-domain/CLAUDE.md)).

## What a bot is built of

`botsCommon` (`common/`, package `bots`, on `core`) has what any bot needs and is not about one job.

- **Direct style:** plain blocking code on `Wiki[Identity]`, with no `F[_]`, `MonadError` or `sttp.monad`; scalafix's `effectPolymorphism` rule refuses them. Effect polymorphism is the library's, for callers who opt into it.
- **Opening a wiki:** `Sites.open` for a bot that writes fast (several writers where the user has `noratelimit`), `Sites.paced` for one writer paced by its `writeInterval` whatever the user's rights, `Sites.reader` for one that only reads.
- **The contact:** `BotConfig.forSite` refuses a Wikimedia host without an operator contact. `BotConfig.userAgent` gives the project's page as the contact unless `MEDIAWIKI4S_USER_AGENT` is set. That is only for the bots that the privacy rules name ([CLAUDE.md](../CLAUDE.md#privacy-rules)); for another one ask the owner.
- **Every site at once:** `FanOut` (ox). A site's failure stays with it, and an interrupt returns only once every job has ended.
- **What is printed:** an error through `SafeError`, its class and code only; a text from a wiki, a file or the command line through `Shown`, which escapes control and format characters.
- `Terminal`, `Masking`, `CtrlC` and `StopSignal` (the operator's request to stop, read before each unit of writes) are in the published `cli` ([api/cli](../api/cli/CLAUDE.md)).

**A new bot** is split as the others: `core` (the engine, with no `Main` and no console), `ui` when it has a page, and `cli` (`Main`, the options); the oversight bot is one project. Each has the settings of its siblings in `build.sbt` (`compatNotPublished`, `integrationSettings`, `styleChecks`, `botsChecks`, `publish / skip := true`) and is in the aggregate `bots`; `cli` also has `botJar` and the silent logger `slf4j-nop` in its runtime libraries, and its jar is built and started in CI's step "Bot jar" (`.github/workflows/build.yml`). For the documents see [A new module](../CONTRIBUTING.md#a-new-module).

## Texts

`Messages` has a bot's texts in MediaWiki's format, `i18n/{language}.json` beside a class of the bot, over `MessageKey`s (a bot's enum `Label`). The popular and the metrics bot use it.

- `$1` to `$9` and `{{PLURAL:$1|…}}` are filled in; no other call is supported. A value is never read as markup. A plural needs a number, given as an `Int` or a `Long`.
- **`en.json` and `qqq.json`, the notes for translators, have every key.** A text that a language lacks is English.
- `MessagesBehaviours` checks a bot's files in its `LabelsSpec`, which a new bot with texts needs too, since a text that cannot be read is written as it stands and stops no run. A file that is missing or broken fails as `MessagesNotRead` before anything is counted.

## The server of a page

`botsUi` (`ui/`, package `bots.ui`) serves the page of a bot that has one, and has no page of its own.

- **`Server` listens on `127.0.0.1` only,** at a port that the system picks. `Loopback` alone names Jetty.
- **`Guard` checks before any route:** the random token in the address, the `Host`, the path and the method. The body is read only after that, and only up to `MaxBody`. A handler's failure is a fixed 500, told to the sink `failed`.
- **The page's own part:** `botsUi` sets no Content-Security-Policy and escapes nothing. The metrics bot's `Assets` sets one, and a value from a wiki is escaped where the page is made. What `failed` prints goes through `SafeError`.
- **A request has a platform thread, never a virtual one:** `SignIn` waits inside `synchronized`, which on Java 21 to 23 holds up all virtual threads.
- `Browser` uses the system's own command and never AWT, whose libraries a native executable would need beside it.
- `Serving.run` is a bot's command `ui`. With `--no-browser` it prints the address alone and ends with its input; the desktop app relies on both.

## The sign-in

`SignIn` holds the one Wikimedia account of a server, over OAuth 2 on Meta (`WikimediaSignIn`).

- `credentials()` refreshes a token with less than `SignIn.Margin` left. Every new refresh token goes to the `Keeper`, when there is one: the system's store, never a file of the bot.
- `RedirectListener` hears the browser's return on a port and a server of its own for each sign-in, since a registered address cannot carry the token.
- `ProjectClientId` is empty until the organisation's consumer is registered. Without it or `MEDIAWIKI4S_OAUTH2_CLIENT_ID` no page shows a button.
