//! The app's window: the starting page, then the bot's.

use std::path::PathBuf;
use std::sync::mpsc::Receiver;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::{env, io, thread};

use tauri::webview::NewWindowResponse;
use tauri::{App, AppHandle, Manager, WebviewUrl, WebviewWindow, WebviewWindowBuilder};
use url::{form_urlencoded, Url};

use crate::bot::{agent, Bot, Event, Voice};
use crate::keeper::{self, Store, System};

/// The bot's executable, beside the app's own in every installer.
const PROGRAM: &str = "mediawiki4s-popular-bot";

/// The bot while the window is open.
struct Running(Mutex<Option<Bot>>);

/// Opens the window and starts the bot for it; a bot that does not start is told in the window.
pub fn open(app: &mut App) -> tauri::Result<()> {
    let page = Arc::new(Mutex::new(None));
    let allowed = page.clone();
    let window = WebviewWindowBuilder::new(app, "main", WebviewUrl::default())
        .title("Popular articles")
        .inner_size(1100.0, 800.0)
        .on_navigation(move |url| may_open(url, lock(&allowed).as_ref()))
        .on_new_window(|_, _| NewWindowResponse::Deny)
        .build()?;
    let (bot, events) = match start_bot(app) {
        Ok((bot, events)) => {
            let voice = bot.voice();
            (Some(bot), Ok((events, voice)))
        }
        Err(error) => (None, Err(format!("The bot did not start: {error}"))),
    };
    app.manage(Running(Mutex::new(bot)));
    thread::spawn(move || match events {
        Ok((events, voice)) => follow(&window, &page, &events, &voice, &System::SIGN_IN),
        Err(message) => go(&window, told(&message)),
    });
    Ok(())
}

/// Ends the bot, when the app ends.
pub fn close(app: &AppHandle) {
    let bot = app
        .try_state::<Running>()
        .and_then(|running| lock(&running.0).take());
    if let Some(bot) = bot {
        bot.stop();
    }
}

fn start_bot(app: &App) -> io::Result<(Bot, Receiver<Event>)> {
    let program =
        env::current_exe()?.with_file_name(format!("{PROGRAM}{}", env::consts::EXE_SUFFIX));
    let own = env::var("MEDIAWIKI4S_USER_AGENT").ok();
    let version = app.package_info().version.to_string();
    Bot::start(&program, &folder(app)?, &agent(own, &version))
}

/// Where the paths typed on the page begin: the person's documents, else their home folder.
fn folder(app: &App) -> io::Result<PathBuf> {
    let paths = app.path();
    [paths.document_dir(), paths.home_dir()]
        .into_iter()
        .flatten()
        .find(|folder| folder.is_dir())
        .ok_or_else(|| io::Error::other("neither a documents nor a home folder was found"))
}

/// Shows the bot's page and its end, and keeps its sign-in in `store`. The page is shown before the
/// store is asked, which may ask the person in turn.
fn follow(
    window: &WebviewWindow,
    page: &Mutex<Option<Url>>,
    events: &Receiver<Event>,
    voice: &Voice,
    store: &impl Store,
) {
    for event in events {
        match event {
            Event::Address(address) => {
                *lock(page) = Some(address.clone());
                go(window, address);
                if let Some(line) = keeper::resume(store) {
                    voice.say(&line);
                }
            }
            Event::Keep(token) => voice.say(keeper::keep(store, &token)),
            Event::Forget => store.clear(),
            Event::Ended(said) => {
                *lock(page) = None;
                go(window, told(&said));
            }
        }
    }
}

fn go(window: &WebviewWindow, url: Url) {
    // It fails only for a window that has closed.
    let _ = window.navigate(url);
}

fn lock<A>(value: &Mutex<A>) -> MutexGuard<'_, A> {
    value.lock().unwrap_or_else(PoisonError::into_inner)
}

/// Whether the window may go to `url`: anything under the bot's address while it serves, else the
/// app's own page, so that the window's "back" does not lead from the bot to "Starting…".
pub fn may_open(url: &Url, bot: Option<&Url>) -> bool {
    match bot {
        Some(bot) => same_place(url, bot) && url.path().starts_with(bot.path()),
        None => same_place(url, &start()),
    }
}

fn same_place(one: &Url, other: &Url) -> bool {
    let place = |url: &Url| {
        let user = (url.username().to_string(), url.password().map(String::from));
        (
            url.scheme().to_string(),
            user,
            url.host_str().map(String::from),
            url.port(),
        )
    };
    place(one) == place(other)
}

/// The starting page's address with what the bot said at its end.
pub fn told(said: &str) -> Url {
    let mut url = start();
    let fragment = form_urlencoded::Serializer::new(String::new())
        .append_pair("ended", said)
        .finish();
    url.set_fragment(Some(&fragment));
    url
}

/// The address Tauri serves the app's own page at.
fn start() -> Url {
    let address = if cfg!(windows) {
        "http://tauri.localhost/"
    } else {
        "tauri://localhost/"
    };
    Url::parse(address).expect("a constant address")
}

#[cfg(test)]
mod tests {
    use super::*;

    const BOT: &str = "http://127.0.0.1:40123/0123abcd/";

    fn url(text: &str) -> Url {
        Url::parse(text).unwrap()
    }

    #[test]
    fn while_the_bot_serves_only_its_pages_open() {
        let bot = url(BOT);
        for page in ["", "review/7", "assets/htmx.js", "?step=2#top"] {
            assert!(may_open(&bot.join(page).unwrap(), Some(&bot)), "{page}");
        }
        // The window's "back" would leave the person at "Starting…"
        assert!(!may_open(&start(), Some(&bot)));
        for other in [
            "http://127.0.0.1:40124/0123abcd/",
            "http://127.0.0.1:40123/0123abce/",
            "http://127.0.0.1:40123/0123abcdef/",
            "http://127.0.0.1:40123/0123abcd/../other/",
            "http://127.0.0.1:40123/",
            "http://localhost:40123/0123abcd/",
            "https://127.0.0.1:40123/0123abcd/",
            "http://someone@127.0.0.1:40123/0123abcd/",
            "https://example.org/0123abcd/",
            "file:///0123abcd/",
            "javascript:alert(1)",
            "about:blank",
        ] {
            assert!(!may_open(&url(other), Some(&bot)), "{other}");
        }
    }

    #[test]
    fn without_a_bot_only_the_apps_page_opens() {
        assert!(may_open(&start(), None));
        assert!(may_open(&told("broken"), None));
        assert!(!may_open(&url(BOT), None));
    }

    #[test]
    fn what_the_bot_said_reaches_the_page_whole() {
        let said = "100% & <b>broken</b> #1\nрядок + ще";
        let page = told(said);
        assert_eq!(page.path(), start().path());
        let pairs: Vec<_> = url::form_urlencoded::parse(page.fragment().unwrap_or("").as_bytes())
            .into_owned()
            .collect();
        assert_eq!(pairs, [("ended".to_string(), said.to_string())]);
    }
}
