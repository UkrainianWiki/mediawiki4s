//! The sign-in kept between runs, in the system's credential store.

use keyring::{Entry, Error};

/// The entry's service in the store, as the person sees it there.
const SERVICE: &str = "mediawiki4s-popular";

/// Where the sign-in's token is kept. Nothing here says why a store failed: the page tells the
/// person that the sign-in is not kept, and everything else works without one.
pub trait Store {
    fn load(&self) -> Option<String>;
    /// Keeps `token` in place of the one before; whether it did.
    fn save(&self, token: &str) -> bool;
    fn clear(&self);
}

/// Keychain Services, the Windows Credential Manager or the Secret Service.
pub struct System {
    /// The entry's name beside the service's.
    entry: &'static str,
}

impl System {
    /// The entry of the Wikimedia sign-in.
    pub const SIGN_IN: System = System {
        entry: "wikimedia-sign-in",
    };

    fn entry(&self) -> Result<Entry, Error> {
        Entry::new(SERVICE, self.entry)
    }
}

impl Store for System {
    fn load(&self) -> Option<String> {
        let kept = self.entry().and_then(|entry| entry.get_secret()).ok()?;
        String::from_utf8(kept).ok()
    }

    // As bytes: Windows takes 2,560 of them, and a password there is written with two a character.
    fn save(&self, token: &str) -> bool {
        self.entry()
            .and_then(|entry| entry.set_secret(token.as_bytes()))
            .is_ok()
    }

    fn clear(&self) {
        // There may be none.
        let _ = self.entry().and_then(|entry| entry.delete_credential());
    }
}

/// The line that gives the bot the kept sign-in, or says that there is none.
pub fn resume(store: &impl Store) -> String {
    match store.load().filter(|token| one_word(token)) {
        Some(token) => format!("sign-in {token}"),
        None => "nothing-kept".to_string(),
    }
}

/// Keeps the bot's token and gives the line that answers it. The wiki takes a token once, so one
/// that cannot be kept leaves no older one behind.
pub fn keep(store: &impl Store, token: &str) -> &'static str {
    if one_word(token) && store.save(token) {
        "kept"
    } else {
        store.clear();
        "not-kept"
    }
}

fn one_word(token: &str) -> bool {
    !token.is_empty() && !token.contains(|c: char| c.is_whitespace() || c.is_control())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::RefCell;

    struct Memory {
        kept: RefCell<Option<String>>,
        works: bool,
    }

    impl Store for Memory {
        fn load(&self) -> Option<String> {
            self.kept.borrow().clone()
        }
        fn save(&self, token: &str) -> bool {
            if self.works {
                self.kept.replace(Some(token.to_string()));
            }
            self.works
        }
        fn clear(&self) {
            self.kept.replace(None);
        }
    }

    fn memory(kept: Option<&str>, works: bool) -> Memory {
        Memory {
            kept: RefCell::new(kept.map(String::from)),
            works,
        }
    }

    #[test]
    fn the_last_token_kept_is_given_back() {
        let store = memory(None, true);
        assert_eq!(resume(&store), "nothing-kept");
        assert_eq!(keep(&store, "first"), "kept");
        assert_eq!(keep(&store, "second"), "kept");
        assert_eq!(resume(&store), "sign-in second");
        store.clear();
        assert_eq!(resume(&store), "nothing-kept");
    }

    /// It writes to the system's store, under a name of its own: `cargo test -- --ignored`.
    #[test]
    #[ignore = "needs the system's credential store"]
    fn the_systems_store_keeps_a_long_token_and_forgets_it() {
        let store = System { entry: "test" };
        // Windows takes no more than 2,560 bytes, and a Wikimedia token has about 900.
        let token = "x".repeat(2500);
        assert_eq!(keep(&store, "first"), "kept");
        assert_eq!(keep(&store, &token), "kept");
        assert_eq!(resume(&store), format!("sign-in {token}"));
        store.clear();
        assert_eq!(resume(&store), "nothing-kept");
        store.clear();
    }

    #[test]
    fn a_store_that_fails_is_told_and_leaves_no_used_token() {
        let store = memory(Some("used"), false);
        assert_eq!(keep(&store, "next"), "not-kept");
        assert_eq!(resume(&store), "nothing-kept");
    }

    #[test]
    fn a_token_of_more_than_a_word_never_becomes_a_line() {
        let store = memory(Some("two\nlines"), true);
        assert_eq!(resume(&store), "nothing-kept");
        assert_eq!(keep(&store, "two words"), "not-kept");
        assert_eq!(keep(&store, ""), "not-kept");
    }
}
