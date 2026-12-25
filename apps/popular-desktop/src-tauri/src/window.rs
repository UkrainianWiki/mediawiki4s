//! The app's window: the starting page, then the bot's.

use std::path::PathBuf;
use std::sync::mpsc::Receiver;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::{env, io, thread};

use tauri::webview::NewWindowResponse;
use tauri::{App, AppHandle, Manager, WebviewUrl, WebviewWindow, WebviewWindowBuilder};
use url::{form_urlencoded, Url};

use crate::bot::{agent, Bot, Event};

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
        Ok((bot, events)) => (Some(bot), Ok(events)),
        Err(error) => (None, Err(format!("The bot did not start: {error}"))),
    };
    app.manage(Running(Mutex::new(bot)));
    thread::spawn(move || match events {
        Ok(events) => follow(&window, &page, &events),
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

fn follow(window: &WebviewWindow, page: &Mutex<Option<Url>>, events: &Receiver<Event>) {
    for event in events {
        let (address, next) = match event {
            Event::Address(address) => (Some(address.clone()), address),
            Event::Ended(said) => (None, told(&said)),
        };
        *lock(page) = address;
        go(window, next);
    }
}

fn go(window: &WebviewWindow, url: Url) {
    // It fails only for a window that has closed.
    let _ = window.navigate(url);
}

fn lock<A>(value: &Mutex<A>) -> MutexGuard<'_, A> {
    value.lock().unwrap_or_else(PoisonError::into_inner)
}

/// Whether the window may go to `url`: the app's own page, or anything under the bot's address.
pub fn may_open(url: &Url, bot: Option<&Url>) -> bool {
    same_place(url, &start())
        || bot.is_some_and(|bot| same_place(url, bot) && url.path().starts_with(bot.path()))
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
    fn the_window_opens_the_apps_page_and_the_bots_only() {
        let bot = url(BOT);
        for own in [start(), told("broken"), bot.clone()] {
            assert!(may_open(&own, Some(&bot)), "{own}");
        }
        for page in ["review/7", "assets/htmx.js", "?step=2#top"] {
            assert!(may_open(&bot.join(page).unwrap(), Some(&bot)), "{page}");
        }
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
    fn before_the_bots_address_only_the_apps_page_opens() {
        assert!(may_open(&start(), None));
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
