//! Answers the cases of parser-features with rWikiText, by the protocol of ../README.md. A panic of
//! the parser ends the process, and `run.py` asks the others in a new one.

use rwikitext::{
    convert_with_options, ConversionOptions, ConversionRequest, FileInfo, Format, LookupError,
    WikiContext, WikiData,
};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::io::{stdin, stdout, BufRead, Write};

const VERSION: &str = "1.0.1";
/// The one file that the wiki of the probes has.
const EXAMPLE: &str = "File:Example.png";

/// The pages of a case. The parser asks for them by MediaWiki's English names of namespaces.
struct Pages {
    texts: HashMap<String, String>,
}

impl WikiData for Pages {
    fn template_text(&self, title: &str) -> Result<Option<String>, LookupError> {
        Ok(self.texts.get(title).cloned())
    }

    fn page_exists(&self, title: &str) -> Result<Option<bool>, LookupError> {
        Ok(Some(self.texts.contains_key(title)))
    }

    /// The file of the probes, or one of the case, which is told as its page `Media:…`.
    fn file_info(&self, title: &str) -> Result<Option<FileInfo>, LookupError> {
        if title == EXAMPLE {
            return Ok(Some(FileInfo {
                url: "https://upload.example.org/local/7/70/Example.png".into(),
                width: Some(400),
                height: Some(300),
            }));
        }
        let name = title.strip_prefix("File:").unwrap_or(title).replace(' ', "_");
        Ok(self.texts.contains_key(&format!("Media:{name}")).then(|| FileInfo {
            url: format!("https://upload.example.org/local/{name}"),
            width: None,
            height: None,
        }))
    }
}

/// A title of the wiki as the parser asks for it: `Шаблон:Одна назва` is `Template:Одна_назва`.
fn canonical(title: &str, names: &HashMap<String, String>) -> String {
    let title = title.replace(' ', "_");
    match title.split_once(':') {
        Some((prefix, name)) => match names.get(&prefix.to_lowercase()) {
            Some(english) => format!("{english}:{name}"),
            None => title.clone(),
        },
        None => title,
    }
}

/// The English names of namespaces by the wiki's own, both with underscores.
fn names_of(site: &Value) -> HashMap<String, String> {
    let spaces = site["query"]["namespaces"].as_object().expect("namespaces");
    spaces
        .values()
        .filter_map(|one| Some((one["name"].as_str()?, one["canonical"].as_str()?)))
        .map(|(name, english)| {
            (name.replace(' ', "_").to_lowercase(), english.replace(' ', "_"))
        })
        .collect()
}

fn say(line: &Value) {
    let mut out = stdout().lock();
    writeln!(out, "{line}").and_then(|()| out.flush()).expect("stdout");
}

fn main() {
    let mut input = stdin().lock().lines().map(|line| line.expect("stdin"));
    let first: Value = serde_json::from_str(&input.next().expect("the wiki")).expect("JSON");
    let site = &first["site"];
    let names = names_of(site);
    let language = site["query"]["general"]["lang"].as_str().expect("lang");
    let time = site["time"].as_str().expect("time");
    let time = format!("{}-{}-{}T{}:{}:{}Z", &time[..4], &time[4..6], &time[6..8], &time[8..10],
                       &time[10..12], &time[12..14]);
    say(&json!({"ready": VERSION}));
    for line in input {
        let case: Value = serde_json::from_str(&line).expect("JSON");
        let id = &case["id"];
        let pages = Pages {
            texts: case["pages"].as_object().expect("pages").iter()
                .map(|(title, text)| {
                    (canonical(title, &names), text.as_str().expect("text").to_owned())
                })
                .collect(),
        };
        let context = WikiContext {
            page_title: &canonical(case["title"].as_str().expect("title"), &names),
            site_language: language,
            reference_time: &time,
        };
        let request = ConversionRequest {
            source: Format::Wikitext,
            target: Format::Html,
            input: case["text"].as_str().expect("text"),
            context: &context,
        };
        let options = ConversionOptions { wiki_data: Some(&pages), ..ConversionOptions::default() };
        say(&match convert_with_options(request, options) {
            Ok(result) => {
                let told: Vec<String> =
                    result.diagnostics.iter().map(|one| one.to_string()).collect();
                json!({"id": id, "html": result.content, "told": told})
            }
            Err(error) => json!({"id": id, "failed": error.to_string()}),
        });
    }
}
