# apps/popular-desktop

The popular bot's desktop app ([README](README.md)): a Tauri 2 project in Rust, no part of the sbt build. It is a window over the page of `popular ui --no-browser --sign-in-from-input`, whose native executable it carries as the sidecar `mediawiki4s-popular-bot`. Nothing of the bot is written again here.

In `src-tauri/src/`:

- **`bot.rs`** starts the bot in the person's Documents folder, reads the address from its first line and ends it by closing its input, killing it after `PATIENCE`. A killed app closes the input too.
- **`window.rs`** opens nothing but the app's own page and addresses under the bot's (`may_open`), lets the bot's files, and no others, into the person's downloads, and tells the bot's last lines when it does not start or ends.
- **`keeper.rs`** keeps the sign-in in the system's credential store, **never in a file, never printed**. `cargo test -- --ignored` tries the real store.
- **No Tauri capability is defined,** so no page reaches the app's functions.

`cargo fmt --check`, `cargo clippy --all-targets -- -D warnings` and `cargo test` check it, and `scripts/check-popular-app.py` a built app. CI's workflow `Native` (job `app`) runs them, makes the installers and checks the installed app, but only for a release's tag and when started by hand: **start it on the branch of a pull request that changes the app.**
