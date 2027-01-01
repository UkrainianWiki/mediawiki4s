# Popular articles, the desktop app

The [popular bot](../../bots/popular/README.md) in a window of its own: the most read articles of a
wiki, reviewed and drawn as cards, without installing Java. The window shows the same page as
`popular ui` ([The local UI](../../bots/popular/README.md#the-local-ui)); what you type there, and the
files the bot writes, are described there.

## Installing

CI's workflow `Native` makes an installer for each system for a release's tag and when a maintainer
starts it by hand (`gh workflow run native.yml --ref {branch}`), and keeps it for 7 days (the artifacts
`popular-app-{target}` of the run); no release carries one yet. A pull request does not build or test
the app: for one that changes it, start the workflow on its branch before merging.

| System | File | Needs |
| --- | --- | --- |
| Linux, x64 or arm64 | `.deb`, `.rpm` or `.AppImage` | WebKitGTK 4.1 (Ubuntu 22.04, Debian 12, Fedora and newer), which the `.deb` and `.rpm` ask for |
| macOS, Intel or Apple silicon | `.dmg` | |
| Windows, x64 | `.msi` | WebView2, which Windows 11 has and the installer downloads where it is missing |

The installers are not signed, so the system warns at the first start:

- Windows shows "Windows protected your PC": choose "More info", then "Run anyway".
- macOS refuses to open the app: open System Settings, "Privacy & Security", and choose "Open Anyway"
  beside the app's name.

The app does not update itself: install a newer one over it.

## What it does

- It starts the bot, `mediawiki4s-popular-bot`, which lies beside it, and shows the page the bot
  serves on this computer only. The window opens no other address.
- Closing the window ends the bot, a count that is running included; so does a crash of the app.
- A path typed without a folder, such as `review.tsv`, is in your Documents folder (your home folder
  when there is none).
- "Download" on the page saves the file in your Downloads folder, under another name when that one is
  there already, and the window says where it is.
- "Sign in with Wikimedia", for publishing from the page, opens your own browser
  ([Signing in and publishing](../../bots/popular/README.md#signing-in-and-publishing)). The app keeps
  the sign-in for the next start in the system's credential store, under `mediawiki4s-popular`: Keychain
  on macOS, the Credential Manager on Windows, the Secret Service (GNOME Keyring, KWallet) on Linux.
  It is in no file, and "Sign out" removes it. Without such a store the page says that the sign-in
  lasts until the app closes. Signing out does not withdraw the permission you gave: that is on
  [Special:OAuthManageMyGrants](https://meta.wikimedia.org/wiki/Special:OAuthManageMyGrants).
- The bot's requests name this project's page as their contact. To give your own, set
  `MEDIAWIKI4S_USER_AGENT` before the app starts
  ([the User-Agent policy](https://foundation.wikimedia.org/wiki/Policy:Wikimedia_Foundation_User-Agent_Policy)).
- When the bot does not start, or ends while the window is open, the window says so with the bot's
  last lines.

## Building

It needs Rust 1.97 or newer, Node.js and
[Tauri's system packages](https://v2.tauri.app/start/prerequisites/), and the bot's native executable
([how to build it](../../bots/popular/README.md#the-native-executable)), put here under the name of
the Rust target:

```bash
mkdir -p apps/popular-desktop/src-tauri/binaries
cp bots/popular/cli/target/native/popular \
  "apps/popular-desktop/src-tauri/binaries/mediawiki4s-popular-bot-$(rustc --print host-tuple)"
cd apps/popular-desktop
npm ci
npx tauri build    # the installers, in src-tauri/target/release/bundle/
```

On Windows both names end in `.exe`, and `vcruntime140.dll` and `vcruntime140_1.dll` of Visual Studio's
`VC/Redist/MSVC/{version}/x64/Microsoft.VC143.CRT` go into `binaries` too: the bot needs them, and a clean
Windows lacks them. `cargo test` in `src-tauri` runs the app's tests, and
`scripts/check-popular-app.py {the app's executable}` starts a built app and checks that its window
opens the bot's page and that no bot stays behind (on Linux under `xvfb-run -a`, with `xdotool`).
`cargo test -- --ignored` tries the system's credential store, in an entry of its own that it removes.

The code is small on purpose: `src/bot.rs` starts, watches and ends the bot, `src/window.rs` is the
window (`src/notice.js` its notice of a saved file), `src/keeper.rs` keeps the sign-in, and `ui/` is the page shown while the bot starts or when it has ended. The icons are made from
`app-icon.svg` with `npx tauri icon`.
