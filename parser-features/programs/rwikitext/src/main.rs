//! The probes of runs.py with rWikiText: see ../../README.md. It turns wikitext into HTML and back,
//! and a call stands in that HTML as an attribute, `data-mw`, where it is read and changed.

use rwikitext::{
    convert_with_options, ConversionOptions, ConversionRequest, Format, LookupError, WikiContext,
    WikiData,
};
use serde_json::{json, Value};
use std::io::{stdin, stdout, BufRead, Write};

/// A template that says only that it is there: what it holds is nothing to its call.
struct Pages;

impl WikiData for Pages {
    fn template_text(&self, _title: &str) -> Result<Option<String>, LookupError> {
        Ok(Some("шаблон".into()))
    }
}

fn converted(source: Format, target: Format, input: &str, title: &str) -> Result<String, String> {
    let context = WikiContext { page_title: title, ..WikiContext::default() };
    let request = ConversionRequest { source, target, input, context: &context };
    let options = ConversionOptions { wiki_data: Some(&Pages), ..ConversionOptions::default() };
    convert_with_options(request, options)
        .map(|result| result.content)
        .map_err(|error| error.to_string())
}

const ATTRIBUTE: &str = "data-mw=\"";
const ORIGINAL: &str = " data-parsoid=\"";

/// The attributes `data-mw` of a page: where each value stands, and what it says.
fn attributes(html: &str) -> Vec<(std::ops::Range<usize>, Value)> {
    html.match_indices(ATTRIBUTE)
        .filter_map(|(at, _)| {
            let start = at + ATTRIBUTE.len();
            let end = start + html[start..].find('"')?;
            let written = html[start..end]
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&nbsp;", "\u{a0}").replace("&amp;", "&");
            Some((start..end, serde_json::from_str(&written).ok()?))
        })
        .collect()
}

/// The part that is the call of a template with this name, which its link tells.
fn part_of<'a>(said: &'a mut Value, call: &str) -> Option<&'a mut Value> {
    let link: String = call.bytes()
        .map(|one| if one.is_ascii() { char::from(one).into() } else { format!("%{one:02X}") })
        .collect();
    said["parts"].as_array_mut()?.iter_mut().find(|part| {
        part["template"]["target"]["href"].as_str() == Some(&format!("./Template:{link}"))
    })
}

fn answer(case: &Value) -> Result<Value, String> {
    let text = |key: &str| case[key].as_str().expect("a text");
    let mut html = converted(Format::Wikitext, Format::Html, text("text"), text("title"))?;
    let (place, mut said) = attributes(&html)
        .into_iter()
        .find_map(|(place, mut said)| {
            part_of(&mut said, text("call")).is_some().then_some((place, said))
        })
        .ok_or("the parser found no such call")?;
    let call = part_of(&mut said, text("call")).expect("the call");
    let given = call["template"]["params"].as_object_mut().ok_or("a call without parameters")?;
    if case["row"] == "read" {
        return Ok(json!({"value": given.get(text("name")).map(|one| one["wt"].clone())}));
    }
    for (name, value) in case["set"].as_object().into_iter().flatten() {
        given.insert(name.clone(), json!({"wt": value}));
    }
    for name in case["remove"].as_array().into_iter().flatten() {
        given.remove(name.as_str().expect("a name"));
    }
    let written = said.to_string()
        .replace('&', "&amp;").replace('"', "&quot;").replace('<', "&lt;").replace('>', "&gt;");
    html.replace_range(place.clone(), &written);
    if case["remove"].is_array() {
        // The names that the call had when it was read stand in `data-parsoid` too, which may go.
        let from = place.start + written.len();
        let end = from + html[from..].find('>').ok_or("a tag without an end")?;
        if let Some(at) = html[from..end].find(ORIGINAL) {
            let value = from + at + ORIGINAL.len();
            let stop = value + html[value..].find('"').ok_or("a value without an end")? + 1;
            html.replace_range(from + at..stop, "");
        }
    }
    Ok(json!({"text": converted(Format::Html, Format::Wikitext, &html, text("title"))?}))
}

fn say(line: &Value) {
    let mut out = stdout().lock();
    writeln!(out, "{line}").and_then(|()| out.flush()).expect("stdout");
}

fn main() {
    let mut input = stdin().lock().lines().map(|line| line.expect("stdin"));
    input.next().expect("the first line");
    say(&json!({"ready": "1.0.1"}));
    for line in input {
        let case: Value = serde_json::from_str(&line).expect("JSON");
        let mut said = match case["row"].as_str().expect("a row") {
            "read" | "change" | "stays" => {
                answer(&case).unwrap_or_else(|error| json!({"failed": error}))
            }
            row => json!({"cannot": row}),
        };
        said["id"] = case["id"].clone();
        say(&said);
    }
}
