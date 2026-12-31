//! Answers the cases of parser-features with scatter-wikitext-expand, by the protocol of
//! ../README.md. A panic of the parser ends the process, and `run.py` asks the others in a new one.

use scatter_wikitext_expand::{ExpandHost, Registry, Transcluded, census, expand_for_view};
use serde_json::{Value, json};
use std::cell::RefCell;
use std::collections::{BTreeSet, HashMap};
use std::io::{BufRead, Write, stdin, stdout};

const VERSION: &str = "0.2.0";
const MAIN: i64 = 0;
const MESSAGE: i64 = 8;
const TEMPLATE: i64 = 10;
/// What no title may have.
const FORBIDDEN: &[char] = &['<', '>', '[', ']', '{', '}', '|', '#', '\n'];

/// A title: the number of its namespace, and its name there.
type Title = (i64, String);

/// The wiki: its names of namespaces and of functions, and its messages.
struct Wiki {
    /// Numbers by each name of a namespace, in small letters.
    numbers: HashMap<String, i64>,
    names: HashMap<i64, String>,
    messages: HashMap<String, String>,
    /// The wiki's variables and functions, in the parser's own form.
    words: Registry,
}

fn text(value: &Value) -> &str {
    value.as_str().expect("text")
}

fn upper_first(name: &str) -> String {
    let mut letters = name.chars();
    letters.next().map_or_else(String::new, |first| {
        first.to_uppercase().collect::<String>() + letters.as_str()
    })
}

impl Wiki {
    fn new(site: &Value) -> Self {
        let query = &site["query"];
        let mut numbers = HashMap::new();
        let mut names = HashMap::new();
        for one in query["namespaces"].as_object().expect("namespaces").values() {
            let id = one["id"].as_i64().expect("id");
            names.insert(id, text(&one["name"]).to_owned());
            for name in [one["name"].as_str(), one["canonical"].as_str()].into_iter().flatten() {
                numbers.insert(name.to_lowercase(), id);
            }
        }
        for one in query["namespacealiases"].as_array().into_iter().flatten() {
            numbers.insert(text(&one["alias"]).to_lowercase(), one["id"].as_i64().expect("id"));
        }
        let messages = site["messages"].as_object().expect("messages").iter()
            .map(|(key, message)| (upper_first(&key.replace('_', " ")), text(message).to_owned()))
            .collect();
        Self { numbers, names, messages, words: words_of(query) }
    }

    /// The title of a name; `None` when it is none.
    fn title(&self, name: &str, default: i64) -> Option<Title> {
        let name = name.replace('_', " ");
        let (default, name) = match name.trim().strip_prefix(':') {
            Some(rest) => (MAIN, rest.trim().to_owned()),
            None => (default, name.trim().to_owned()),
        };
        let own = name.split_once(':').and_then(|(prefix, rest)| {
            Some((*self.numbers.get(&prefix.trim().to_lowercase())?, rest.trim()))
        });
        let (space, name) = own.unwrap_or((default, &name));
        (!name.is_empty() && !name.contains(FORBIDDEN)).then(|| (space, upper_first(name)))
    }

    fn written(&self, (space, name): &Title) -> String {
        match self.names.get(space).filter(|own| !own.is_empty()) {
            Some(own) => format!("{own}:{name}"),
            None => name.clone(),
        }
    }
}

/// The variables and functions of the wiki as the registry that the parser's census takes. The
/// status says nothing here: it is asked only which word stands there.
fn words_of(query: &Value) -> Registry {
    let used: BTreeSet<&str> = ["functionhooks", "variables"].iter()
        .flat_map(|list| query[list].as_array().expect("a list"))
        .map(text)
        .collect();
    let mut functions = toml::Table::new();
    for word in query["magicwords"].as_array().expect("magicwords") {
        let name = text(&word["name"]);
        if !used.contains(name) {
            continue;
        }
        let mut spellings = BTreeSet::new();
        for alias in word["aliases"].as_array().expect("aliases") {
            let alias = text(alias).trim_start_matches('#').trim_end_matches(':');
            spellings.insert(alias.to_owned());
            // The census reads a name with `#` in small letters, whatever the wiki says of it.
            spellings.insert(format!("#{}", alias.to_lowercase()));
            if word["case-sensitive"].as_bool() != Some(true) {
                spellings.insert(alias.to_lowercase());
            }
        }
        let mut entry = toml::Table::new();
        entry.insert("status".into(), "chip".into());
        entry.insert("synonyms".into(), spellings.into_iter().collect::<Vec<_>>().into());
        functions.insert(format!("={name}"), entry.into());
    }
    let mut file = toml::Table::new();
    file.insert("function".into(), functions.into());
    Registry::parse(&file.to_string()).expect("the wiki's registry")
}

/// The pages of a case, and what the parser took for a template though it is a word of the wiki.
struct Pages<'a> {
    wiki: &'a Wiki,
    texts: HashMap<Title, String>,
    lacks: RefCell<BTreeSet<String>>,
}

impl Pages<'_> {
    /// Notes a variable or a function, by any of its names, as `names.json` calls it.
    fn lack(&self, spelling: &str) {
        let words = &self.wiki.words;
        let own = spelling.strip_prefix('=').or_else(|| {
            words.canonical_magic(spelling)
                .or_else(|| words.canonical_magic(&spelling.to_lowercase()))
                .map(|name| name.trim_start_matches('='))
        });
        if let Some(name) = own {
            self.lacks.borrow_mut().insert(name.to_owned());
        }
    }
}

impl ExpandHost for Pages<'_> {
    fn transclude(&self, name: &str) -> Option<Transcluded> {
        let title = self.wiki.title(name, TEMPLATE)?;
        let page = self.texts.get(&title);
        if page.is_none() {
            self.lack(name.split(':').next().unwrap_or(name).trim());
        }
        Some(page.map_or_else(
            || Transcluded::Missing(self.wiki.written(&title)),
            |page| Transcluded::Found(page.clone()),
        ))
    }

    fn message(&self, key: &str) -> Option<String> {
        let key = upper_first(&key.replace('_', " "));
        self.texts.get(&(MESSAGE, key.clone())).or_else(|| self.wiki.messages.get(&key)).cloned()
    }
}

fn say(line: &Value) {
    let mut out = stdout().lock();
    writeln!(out, "{line}").and_then(|()| out.flush()).expect("stdout");
}

fn main() {
    let mut input = stdin().lock().lines().map(|line| line.expect("stdin"));
    let first: Value = serde_json::from_str(&input.next().expect("the wiki")).expect("JSON");
    let wiki = Wiki::new(&first["site"]);
    say(&json!({"ready": VERSION}));
    for line in input {
        let case: Value = serde_json::from_str(&line).expect("JSON");
        let id = &case["id"];
        if case["want"] == "html" {
            say(&json!({"id": id, "cannot": "html"}));
            continue;
        }
        let pages = Pages {
            wiki: &wiki,
            texts: case["pages"].as_object().expect("pages").iter()
                .filter_map(|(title, page)| Some((wiki.title(title, MAIN)?, text(page).to_owned())))
                .collect(),
            lacks: RefCell::default(),
        };
        let answer = expand_for_view(text(&case["text"]), &pages);
        // A call that it does not expand stays in the text; its own census finds those.
        for name in census::scan_with(&answer, &wiki.words).functions.keys() {
            pages.lack(name);
        }
        say(&json!({"id": id, "text": answer, "lacks": *pages.lacks.borrow()}));
    }
}
