//! Answers the cases of parser-features with WikiOxide, by the protocol of ../README.md. It puts
//! templates in and gives the words of the page then, not its wikitext. A panic of the parser ends
//! the process, and `run.py` asks the others in a new one.

use serde_json::{json, Value};
use std::collections::HashSet;
use std::io::{stdin, stdout, BufRead, Write};
use std::sync::Arc;
use wikioxide::{
    DocumentView, ExistenceMap, ExistenceProvider, ExistenceRecord, ExpandOutcome, ExtTagContent,
    InMemoryTemplateStore, MagicWordDef, MonthNames, NamespaceDef, PageContext, ParsedDocument,
    ProviderError, Section, SiteConfig, Span, Timestamp, Title, WikitextParser,
};

const VERSION: &str = "0.1.1";
/// The tags whose text the parser's own settings for a wiki have as wikitext.
const INLINE: &[&str] = &["ref", "poem"];
/// What the parser does not tell, or tells without its place: see ../parser.json.
const LACKS: &[&str] =
    &["parameter", "tag", "comment", "includeonly", "noinclude", "onlyinclude", "file"];
const MONTHS: [&str; 12] = [
    "january", "february", "march", "april", "may", "june", "july", "august", "september",
    "october", "november", "december",
];
const ABBREVIATIONS: [&str; 12] =
    ["jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"];

fn text(value: &Value) -> &str {
    value.as_str().expect("text")
}

fn list(value: &Value) -> impl Iterator<Item = &Value> {
    value.as_array().into_iter().flatten()
}

/// The letters of `linktrail`, `/^([a-z]+)(.*)$/sD`, as the parser takes them: `a-z`.
fn trail_of(pattern: &str) -> String {
    let class = pattern.split_once('[').and_then(|(_, rest)| rest.split_once("]+"))
        .map_or("", |(class, _)| class);
    let mut parts = class.split("\\x{");
    let mut letters = parts.next().unwrap_or_default().to_owned();
    for part in parts {
        let (code, rest) = part.split_once('}').expect("a code");
        let code = u32::from_str_radix(code, 16).expect("a number");
        letters.push(char::from_u32(code).expect("a letter"));
        letters.push_str(rest);
    }
    letters
}

/// The wiki as the parser takes it: its namespaces, words, tags, addresses and months.
fn config_of(site: &Value) -> SiteConfig {
    let query = &site["query"];
    let general = &query["general"];
    let mut config = SiteConfig::builder(text(&general["lang"]), text(&general["sitename"]));
    let spaces = query["namespaces"].as_object().expect("namespaces");
    // Two namespaces with one name would be an error of the settings: the first has it.
    let mut taken: HashSet<String> = spaces.values()
        .flat_map(|one| [one["name"].as_str(), one["canonical"].as_str()])
        .flatten().map(str::to_lowercase).collect();
    for one in spaces.values() {
        let id = one["id"].as_i64().expect("id");
        let aliases: Vec<&str> = list(&query["namespacealiases"])
            .filter(|alias| alias["id"] == one["id"])
            .map(|alias| text(&alias["alias"]))
            .filter(|alias| taken.insert(alias.to_lowercase()))
            .collect();
        config = config.namespace(NamespaceDef::new(
            i32::try_from(id).expect("a small id"),
            one["canonical"].as_str().unwrap_or_default(),
            text(&one["name"]),
            aliases,
            one["case"] == "first-letter",
        ));
    }
    for word in list(&query["magicwords"]) {
        config = config.magic_word(MagicWordDef::new(
            text(&word["name"]),
            list(&word["aliases"]).map(text),
            word["case-sensitive"] == true,
        ));
    }
    for tag in list(&query["extensiontags"]) {
        let name = text(tag).trim_matches(['<', '>']);
        let content = if INLINE.contains(&name) {
            ExtTagContent::InlineWikitext
        } else {
            ExtTagContent::Opaque
        };
        config = config.ext_tag(name, content);
    }
    let month = |name: &str| site["messages"][name].as_str().map(str::to_owned);
    let named = |names: [&str; 12], ending: &str| {
        names.map(|name| month(&format!("{name}{ending}")).unwrap_or_else(|| name.to_owned()))
    };
    let mut nominative = MONTHS;
    nominative[4] = "may_long";
    config
        .months(MonthNames {
            genitive: named(MONTHS, "-gen"),
            nominative: named(nominative, ""),
            abbreviations: named(ABBREVIATIONS, ""),
        })
        .protocols(list(&query["protocols"]).map(text))
        .interwiki(list(&query["interwikimap"]).map(|one| text(&one["prefix"])))
        .link_trail(trail_of(text(&general["linktrail"])))
        .lang_converter(general["variants"].is_array())
        .build()
        .expect("the wiki's settings")
}

/// The seconds since 1970 of `20260102030405`.
fn seconds(time: &str) -> i64 {
    let part = |from: usize, until: usize| time[from..until].parse::<i64>().expect("a number");
    let (year, month, day) = (part(0, 4), part(4, 6), part(6, 8));
    // Days by the calendar whose years begin in March.
    let years = if month <= 2 { year - 1 } else { year };
    let days = 365 * years + years / 4 - years / 100 + years / 400
        + (153 * ((month + 9) % 12) + 2) / 5 + day - 1 - 719_468;
    ((days * 24 + part(8, 10)) * 60 + part(10, 12)) * 60 + part(12, 14)
}

/// The pages of a case, which are all that the wiki has.
struct Pages(HashSet<Title>);

impl ExistenceProvider for Pages {
    fn lookup(&self, titles: &[Title]) -> Result<ExistenceMap, ProviderError> {
        Ok(titles.iter()
            .map(|title| {
                let exists = self.0.contains(title);
                (title.clone(), ExistenceRecord { exists, hidden_category: None })
            })
            .collect())
    }
}

/// The elements that the parser tells of a page.
fn tree_of(page: &str, doc: &ParsedDocument) -> Vec<Value> {
    // The parser counts bytes, and an element is told in characters.
    let at = |span: Span| [page[..span.start].chars().count(), page[..span.end].chars().count()];
    let mut found: Vec<Value> = doc.templates().iter()
        .map(|call| {
            // By its names alone it is not told whether an argument goes by its place.
            let args: Vec<Value> = call.params().iter()
                .map(|(name, value)| {
                    json!({"name": name, "value": value, "place": name.parse::<u32>().is_ok()})
                })
                .collect();
            json!({"kind": "template", "at": call.span().map(at), "name": call.name_raw(),
                   "args": args})
        })
        .collect();
    let mut sections: Vec<&Section> = doc.sections().iter().collect();
    while let Some(one) = sections.pop() {
        let title = one.title_span();
        found.push(json!({"kind": "heading", "at": at(one.heading_span()), "level": one.level(),
                          "title": &page[title.start..title.end]}));
        sections.extend(one.children());
    }
    // It has a field for the place of a link, which is empty.
    found.extend(doc.links().iter()
        .map(|one| json!({"kind": "link", "target": one.target().text()})));
    found.extend(doc.categories().iter()
        .map(|one| json!({"kind": "category", "target": one.category().text()})));
    found.extend(doc.interlanguage_links().iter().map(|one| {
        json!({"kind": "language", "target": format!("{}:{}", one.prefix(), one.target())})
    }));
    found
}

fn say(line: &Value) {
    let mut out = stdout().lock();
    writeln!(out, "{line}").and_then(|()| out.flush()).expect("stdout");
}

fn main() {
    let mut input = stdin().lock().lines().map(|line| line.expect("stdin"));
    let first: Value = serde_json::from_str(&input.next().expect("the wiki")).expect("JSON");
    let config = config_of(&first["site"]);
    let now = Timestamp::from_unix(seconds(text(&first["site"]["time"])));
    say(&json!({"ready": VERSION}));
    for line in input {
        let case: Value = serde_json::from_str(&line).expect("JSON");
        let id = &case["id"];
        if case["want"] == "html" {
            say(&json!({"id": id, "cannot": "html"}));
            continue;
        }
        let store = Arc::new(InMemoryTemplateStore::new());
        let mut titles = HashSet::new();
        for (title, page) in case["pages"].as_object().expect("pages") {
            if let Ok(title) = Title::parse(title, &config) {
                titles.insert(title.clone());
                store.insert(title, text(page));
            }
        }
        let parser = WikitextParser::builder()
            .site_config(config.clone())
            .template_source(store)
            .existence_provider(Arc::new(Pages(titles)))
            .build()
            .expect("the parser");
        let title = Title::parse(text(&case["title"]), &config).expect("a title");
        let context = PageContext::for_title(title).at(now);
        let page = text(&case["text"]);
        if case["want"] == "tree" {
            let tree = tree_of(page, &parser.parse(page, &context));
            say(&json!({"id": id, "tree": tree, "back": null, "lacks": LACKS}));
            continue;
        }
        say(&match parser.expand(page, &context) {
            ExpandOutcome::Complete(doc) => {
                let told: Vec<String> = doc.warnings().iter().map(ToString::to_string).collect();
                json!({"id": id, "plain": doc.plain_text(), "told": told})
            }
            ExpandOutcome::MissingTemplates(_) => json!({"id": id, "failed": "MissingTemplates"}),
        });
    }
}
