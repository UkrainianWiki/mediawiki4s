//! The bot's process: started for the window, watched, and ended with it.

use std::collections::VecDeque;
use std::io::{self, BufRead, BufReader, Read, Write};
use std::path::Path;
use std::process::{Child, Command, Stdio};
use std::sync::mpsc::{channel, Receiver, Sender};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::thread;
use std::time::{Duration, Instant};

use url::{Host, Url};

/// How long a bot whose input has closed may take to end.
pub const PATIENCE: Duration = Duration::from_secs(5);

const POLL: Duration = Duration::from_millis(50);

/// How many of the bot's last lines are told when it ends.
const LAST_LINES: usize = 8;

/// What the bot says on its standard output, and its end.
pub enum Event {
    /// The bot serves its page here.
    Address(Url),
    /// The sign-in's token, to be kept in place of the one before; it takes an answer.
    Keep(String),
    /// The kept token is to be forgotten.
    Forget,
    /// The bot has ended, whatever the reason, or gives something else than an address; its last
    /// lines and its exit status.
    Ended(String),
}

/// A running bot. It ends when its input closes, so it never outlives the app: a killed app's pipes
/// are closed by the system.
pub struct Bot {
    child: Arc<Mutex<Child>>,
}

/// Gives a bot lines on its standard input.
#[derive(Clone)]
pub struct Voice(Arc<Mutex<Child>>);

impl Voice {
    /// Says `line`; a bot that has ended hears nothing, and its end is told as an event.
    pub fn say(&self, line: &str) {
        if let Some(input) = lock(&self.0).stdin.as_mut() {
            let _ = input
                .write_all(format!("{line}\n").as_bytes())
                .and_then(|()| input.flush());
        }
    }
}

impl Bot {
    /// Starts `program` as `ui --no-browser --sign-in-from-input` in `folder`, where the paths typed on its page begin,
    /// with `agent` as its User-Agent.
    pub fn start(program: &Path, folder: &Path, agent: &str) -> io::Result<(Bot, Receiver<Event>)> {
        let mut command = Command::new(program);
        command
            .args(["ui", "--no-browser", "--sign-in-from-input"])
            .current_dir(folder)
            .env("MEDIAWIKI4S_USER_AGENT", agent)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped());
        hide_console(&mut command);
        let mut child = command.spawn()?;
        let (stdout, stderr) = (child.stdout.take(), child.stderr.take());
        let bot = Bot {
            child: Arc::new(Mutex::new(child)),
        };
        let (events, received) = channel();
        let watched = bot.child.clone();
        thread::spawn(move || watch(&watched, stdout, stderr, &events));
        Ok((bot, received))
    }

    pub fn voice(&self) -> Voice {
        Voice(self.child.clone())
    }

    /// Closes the bot's input and waits for its end; one that has not ended in `PATIENCE` is killed.
    pub fn stop(self) {
        drop(lock(&self.child).stdin.take());
        let until = Instant::now() + PATIENCE;
        while end(&self.child).is_none() {
            if Instant::now() >= until {
                let mut child = lock(&self.child);
                // Both fail only for a program that has ended meanwhile.
                let _ = child.kill();
                let _ = child.wait();
                return;
            }
            thread::sleep(POLL);
        }
    }
}

/// The page's address as the bot prints it, `http://127.0.0.1:{port}/{token}/`; `None` for any other
/// text, which the window must not open.
pub fn address(line: &str) -> Option<Url> {
    let url = Url::parse(line).ok()?;
    let loopback = matches!(url.host(), Some(Host::Ipv4(ip)) if ip.is_loopback());
    let bare = url.username().is_empty() && url.password().is_none();
    let segments: Vec<&str> = url.path_segments()?.collect();
    let token = matches!(segments[..], [token, ""] if !token.is_empty());
    (url.scheme() == "http" && loopback && bare && url.port().is_some() && token).then_some(url)
}

/// What a line after the address asks for; `None` for any other line.
fn asked(line: &str) -> Option<Event> {
    match line.split_once(' ') {
        Some(("keep", token)) => Some(Event::Keep(token.to_string())),
        None if line == "forget" => Some(Event::Forget),
        _ => None,
    }
}

/// The bot's User-Agent: the person's own, else the project's page as its contact.
pub fn agent(own: Option<String>, version: &str) -> String {
    own.filter(|agent| !agent.trim().is_empty())
        .unwrap_or_else(|| {
            format!("mediawiki4s-popular/{version} (https://github.com/UkrainianWiki/mediawiki4s)")
        })
}

/// Sends the address, then the end with the last lines the bot said on its standard error.
fn watch(
    child: &Mutex<Child>,
    stdout: Option<impl Read>,
    stderr: Option<impl Read + Send + 'static>,
    events: &Sender<Event>,
) {
    let said = thread::spawn(move || last_lines(stderr));
    // A window that is gone needs no event, so a failed send is no failure here and below.
    let mut serving = false;
    for (number, line) in lines(stdout).enumerate() {
        if number == 0 {
            let page = address(&line);
            serving = page.is_some();
            let _ = events.send(page.map_or(Event::Ended(line), Event::Address));
        } else if let Some(event) = asked(&line).filter(|_| serving) {
            let _ = events.send(event);
        }
    }
    let last = said.join().unwrap_or_default();
    let how = loop {
        match end(child) {
            Some(how) => break how,
            None => thread::sleep(POLL),
        }
    };
    let told = format!("{last}\n({how})");
    let _ = events.send(Event::Ended(told.trim_start().to_string()));
}

fn last_lines(from: Option<impl Read>) -> String {
    let mut last = VecDeque::with_capacity(LAST_LINES);
    for line in lines(from) {
        if last.len() == LAST_LINES {
            last.pop_front();
        }
        last.push_back(line);
    }
    Vec::from(last).join("\n")
}

/// The lines of a stream to its end, text that is not UTF-8 included.
fn lines(from: Option<impl Read>) -> impl Iterator<Item = String> {
    from.map(|stream| BufReader::new(stream).split(b'\n'))
        .into_iter()
        .flatten()
        .map_while(Result::ok)
        .map(|line| String::from_utf8_lossy(&line).trim_end().to_string())
}

/// How the program ended, `None` while it runs.
fn end(child: &Mutex<Child>) -> Option<String> {
    match lock(child).try_wait() {
        Ok(status) => status.map(|status| status.to_string()),
        // There is no such process to wait for.
        Err(error) => Some(error.to_string()),
    }
}

fn lock(child: &Mutex<Child>) -> MutexGuard<'_, Child> {
    child.lock().unwrap_or_else(PoisonError::into_inner)
}

/// Without this a console window opens beside the app's on Windows.
#[cfg(windows)]
fn hide_console(command: &mut Command) {
    use std::os::windows::process::CommandExt;
    const CREATE_NO_WINDOW: u32 = 0x0800_0000;
    command.creation_flags(CREATE_NO_WINDOW);
}

#[cfg(not(windows))]
fn hide_console(_: &mut Command) {}

#[cfg(test)]
mod tests {
    use super::*;

    const PAGE: &str = "http://127.0.0.1:40123/0123abcd/";

    #[test]
    fn an_address_is_the_bots_own_or_none() {
        assert_eq!(address(PAGE).map(String::from), Some(PAGE.to_string()));
        for other in [
            "",
            "popular ui: http://127.0.0.1:40123/0123abcd/",
            "https://127.0.0.1:40123/0123abcd/",
            "http://example.org:40123/0123abcd/",
            "http://127.0.0.1/0123abcd/",
            "http://127.0.0.1:40123/",
            "http://someone@127.0.0.1:40123/0123abcd/",
            "http://127.0.0.1:40123/0123abcd/more",
        ] {
            assert_eq!(address(other), None, "{other}");
        }
    }

    #[test]
    fn the_agent_is_the_persons_own_or_the_projects() {
        let own = "Example/1.0 (https://example.org)";
        assert_eq!(agent(Some(own.into()), "1.2.3"), own);
        let project = "mediawiki4s-popular/1.2.3 (https://github.com/UkrainianWiki/mediawiki4s)";
        assert_eq!(agent(None, "1.2.3"), project);
        assert_eq!(agent(Some(" ".into()), "1.2.3"), project);
    }

    #[test]
    fn a_program_that_is_not_there_is_an_error() {
        let folder = std::env::temp_dir();
        assert!(Bot::start(&folder.join("no-such-bot"), &folder, "Example").is_err());
    }

    /// Scripts stand in for the bot where a shell runs them.
    #[cfg(unix)]
    mod with_scripts {
        use super::*;
        use std::fs;
        use std::os::unix::fs::PermissionsExt;
        use std::path::PathBuf;

        /// A script is written and started by one test at a time: a program that another test
        /// starts meanwhile holds the file open, and the system then refuses to run it.
        static ONE: Mutex<()> = Mutex::new(());

        fn started(name: &str, body: &str) -> (Bot, Receiver<Event>, PathBuf) {
            let _one = ONE.lock().unwrap_or_else(PoisonError::into_inner);
            let folder =
                std::env::temp_dir().join(format!("popular-app-{}-{name}", std::process::id()));
            fs::create_dir_all(&folder).unwrap();
            let folder = folder.canonicalize().unwrap();
            let file = folder.join("bot");
            fs::write(&file, format!("#!/bin/sh\n{body}\n")).unwrap();
            fs::set_permissions(&file, fs::Permissions::from_mode(0o755)).unwrap();
            let (bot, events) = Bot::start(&file, &folder, "Example/1.0").unwrap();
            (bot, events, folder)
        }

        fn next(events: &Receiver<Event>) -> Event {
            events.recv_timeout(PATIENCE * 2).expect("an event")
        }

        #[test]
        fn it_is_started_as_a_page_without_a_browser_in_its_folder() {
            let (bot, events, folder) = started(
                "started",
                &format!("echo \"$*|$MEDIAWIKI4S_USER_AGENT|$PWD\" > said; echo {PAGE}; cat"),
            );
            assert!(matches!(next(&events), Event::Address(url) if url.as_str() == PAGE));
            let said = fs::read_to_string(folder.join("said")).unwrap();
            assert_eq!(
                said.trim(),
                format!(
                    "ui --no-browser --sign-in-from-input|Example/1.0|{}",
                    folder.display()
                )
            );
            bot.stop();
        }

        #[test]
        fn stopping_closes_its_input_and_lets_it_end() {
            let (bot, events, folder) = started(
                "stopped",
                &format!("echo {PAGE}; cat > /dev/null; sleep 0.2; echo well > ended"),
            );
            next(&events);
            bot.stop();
            assert!(folder.join("ended").exists());
        }

        #[test]
        fn one_that_does_not_end_is_killed() {
            let (bot, events, _) = started("stubborn", &format!("echo {PAGE}; exec sleep 60"));
            next(&events);
            let from = Instant::now();
            bot.stop();
            assert!(from.elapsed() >= PATIENCE && from.elapsed() < PATIENCE * 2);
        }

        #[test]
        fn its_tokens_are_told_and_it_hears_the_answers() {
            let (bot, events, folder) = started(
                "tokens",
                &format!(
                    "echo {PAGE}; read a; echo other line; echo keep example-token; read b; \
                     echo forget; echo \"$a|$b\" > heard; cat"
                ),
            );
            assert!(matches!(next(&events), Event::Address(_)));
            bot.voice().say("sign-in first");
            assert!(matches!(next(&events), Event::Keep(token) if token == "example-token"));
            bot.voice().say("kept");
            assert!(matches!(next(&events), Event::Forget));
            let voice = bot.voice();
            bot.stop();
            let heard = fs::read_to_string(folder.join("heard")).unwrap();
            assert_eq!(heard.trim(), "sign-in first|kept");
            voice.say("too late");
        }

        #[test]
        fn one_that_refuses_to_start_is_told_in_its_own_last_words() {
            let (_bot, events, _) = started(
                "refused",
                "for i in 1 2 3 4 5 6 7 8 9; do echo line $i >&2; done; echo no contact >&2; exit 2",
            );
            match next(&events) {
                Event::Ended(said) => {
                    assert!(said.contains("line 9\nno contact\n"), "{said}");
                    assert!(said.ends_with("(exit status: 2)"), "{said}");
                    assert!(!said.contains("line 1\n"), "{said}");
                }
                _ => panic!("not its end"),
            }
        }

        #[test]
        fn one_that_ends_later_is_told_too() {
            let (_bot, events, _) =
                started("later", &format!("echo {PAGE}; echo broken >&2; exit 1"));
            assert!(matches!(next(&events), Event::Address(_)));
            assert!(
                matches!(next(&events), Event::Ended(said) if said == "broken\n(exit status: 1)")
            );
        }

        #[test]
        fn one_that_ends_without_a_word_is_told_by_its_status() {
            let (_bot, events, _) = started("silent", "exit 53");
            assert!(matches!(next(&events), Event::Ended(said) if said == "(exit status: 53)"));
        }

        #[test]
        fn a_first_line_that_is_no_address_is_told_and_not_opened() {
            let (bot, events, _) = started("other", "echo http://example.org/; cat");
            assert!(matches!(next(&events), Event::Ended(said) if said == "http://example.org/"));
            bot.stop();
        }
    }
}
