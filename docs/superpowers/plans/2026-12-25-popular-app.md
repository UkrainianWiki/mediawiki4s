# Popular desktop app Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The popular bot as an installed desktop app: a Tauri 2 window over the page the native executable serves.

**Architecture:** `apps/popular-desktop/` holds a small Rust program and one static page. The program starts the bot's executable, which its installer puts beside it, as `popular ui --no-browser`, reads the address from its first line, shows it in the window, and closes the bot's standard input when the window closes. The page of the bot gets no access to the app's own functions.

**Tech Stack:** Rust, Tauri 2 (2.13.1), its command line from npm with a lock file, the native executable of `native.yml`.

**Spec:** `docs/superpowers/specs/2026-12-22-popular-desktop-design.md`, section 5 and "The User-Agent".

## Global Constraints

- The bot is one program: nothing of it is written again in Rust or JavaScript.
- No name, contact or local path in the repository. The User-Agent is the project's: `mediawiki4s-popular/{version} (https://github.com/UkrainianWiki/mediawiki4s)`; `MEDIAWIKI4S_USER_AGENT`, when set, wins.
- Installers: `.deb`, `.rpm`, `.AppImage`; `.dmg`; `.msi`. Unsigned at first (macOS signed ad hoc, which Apple silicon needs), no auto-update, no Windows on ARM.
- Linux is built on Ubuntu 22.04 (WebKitGTK 4.1).
- Actions pinned by commit, `contents: read`, no secret.
- Every pull request is merged only on the owner's approval of it.

## Review Focus

1. The bot does not start (a missing library, a refusal): the window says so with the bot's own words, never a blank or endless "starting".
2. The bot ends while the window is open: the window says so; it does not show a dead page.
3. The app is killed or crashes: no bot stays running.
4. The page, or a link in it, leads elsewhere: the window goes nowhere but the bot's own address.
5. A path typed without a folder: the file is in the person's Documents, not in the app's own folder or `/`.

## Decisions

- The bot is started with Rust's own `Command`, not the shell plugin: the app has no front end that starts programs, and `Command` gives the closing of the input, the working folder and Windows' hidden console directly.
- The bundled executable is named `mediawiki4s-popular-bot`: the `.deb` and `.rpm` put it in `/usr/bin`, where `popular` would be too common a name.
- The working folder is the person's Documents, else their home folder.
- The starting page takes its message from the address's fragment, as text, so it needs no access to the app's functions.
- Attaching installers to a release changes `release.yml`; it is proposed to the owner apart, and here CI keeps the installers for 7 days.

### Task 1: The bot's process

**Files:** Create `apps/popular-desktop/src-tauri/Cargo.toml`, `src/bot.rs` (tests inside).

**Interfaces:** Produces `Bot::start(program: &Path, folder: &Path, agent: &str) -> io::Result<(Bot, Receiver<Event>)>`; `enum Event { Address(Url), Ended(String) }` (the last lines the bot said); `Bot::stop(self)`; `fn address(line: &str) -> Option<Url>`; `fn agent(own: Option<String>, version: &str) -> String`.

- [ ] Tests first, on scripts standing in for the bot: the first line becomes `Address`; an address that is not `http://127.0.0.1:{port}/{token}/` is refused; a program that ends gives `Ended` with what it said on stderr; `stop` closes the input and the program ends; one that ignores its input is killed after `PATIENCE`; `agent` keeps the person's own and else names the project page.
- [ ] Run them: they fail. Implement. Run: pass; `cargo clippy -- -D warnings`, `cargo fmt --check`.
- [ ] Commit.

### Task 2: The window

**Files:** Create `src-tauri/{build.rs, tauri.conf.json, Info.plist, src/main.rs, src/window.rs, icons/}`, `ui/index.html`, `package.json`, `package-lock.json`, `.gitignore`.

**Interfaces:** Consumes Task 1. Produces `fn may_open(url: &Url, bot: Option<&Url>) -> bool`.

- [ ] Test first: `may_open` takes the app's own page and the bot's origin and token, and refuses another port, another token, another host and another scheme.
- [ ] Implement: the window opens on the starting page, goes to the address on `Event::Address`, and to the starting page with the message on `Event::Ended`; closing stops the bot. No capability is defined.
- [ ] Build it in the container with the real executable; drive it under Xvfb: the page is shown (screenshot), closing ends the bot, killing the app ends the bot, a bot that refuses to start is told.
- [ ] Commit.

### Task 3: Installers in CI

**Files:** Modify `.github/workflows/native.yml`; create `scripts/check-popular-app.py`.

- [ ] `check-popular-app.py {app}` starts the app, waits for the bot's process under it, asks its address, ends the app and fails when the bot stays; run it red against a stand-in app that leaves its child running, then green.
- [ ] A job `app` for each target of `native`: the executable from its artifact, the installers, the check on the built app, the installers kept 7 days.
- [ ] Push, open the pull request, read each target's log.

### Task 4: Documents and review

- [ ] `apps/popular-desktop/README.md` (install, the first-start warnings of Windows and macOS, build), the bot's README, `CLAUDE.md` (the app; the User-Agent rule's exception widened to the app), `CONTRIBUTING.md` "CI", the design as built.
- [ ] A fresh reviewer over the whole branch; one fix pass; report.
