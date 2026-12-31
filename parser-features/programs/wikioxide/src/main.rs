//! The probes of runs.py with WikiOxide: see ../../README.md. It gives lists of the calls, the links
//! and the sections of a page. Calls and headings have their places, by which one stands in another;
//! links have none, and tables and lists are only counted.

use serde_json::{json, Value};
use std::io::{stdin, stdout, BufRead, Write};
use wikioxide::{DocumentView, PageContext, ParsedDocument, Section, Span, WikitextParser};

/// The elements in one another by their places.
fn nested(mut found: Vec<(Span, Value)>) -> Vec<Value> {
    found.sort_by_key(|(span, _)| (span.start, std::cmp::Reverse(span.end)));
    let mut made = vec![];
    while !found.is_empty() {
        let (span, mut one) = found.remove(0);
        let inside = found.iter().take_while(|(other, _)| other.start < span.end).count();
        one["children"] = nested(found.drain(..inside).collect()).into();
        made.push(one);
    }
    made
}

fn tree_of(doc: &ParsedDocument) -> Vec<Value> {
    let mut found: Vec<(Span, Value)> = doc.templates().iter()
        .filter_map(|one| Some((one.span()?, json!({"kind": "template", "name": one.name_raw()}))))
        .collect();
    let mut sections: Vec<&Section> = doc.sections().iter().collect();
    while let Some(one) = sections.pop() {
        found.push((one.heading_span(), json!({"kind": "heading", "name": one.level().to_string()})));
        sections.extend(one.children());
    }
    let mut made = nested(found);
    made.extend(doc.links().iter()
        .map(|one| json!({"kind": "link", "name": one.target().text(), "children": []})));
    made
}

fn say(line: &Value) {
    let mut out = stdout().lock();
    writeln!(out, "{line}").and_then(|()| out.flush()).expect("stdout");
}

fn main() {
    let mut input = stdin().lock().lines().map(|line| line.expect("stdin"));
    input.next().expect("the first line");
    let parser = WikitextParser::builder().build().expect("the parser");
    say(&json!({"ready": "0.1.1"}));
    for line in input {
        let case: Value = serde_json::from_str(&line).expect("JSON");
        let text = |key: &str| case[key].as_str().expect("a text");
        let doc = parser.parse(text("text"), &PageContext::default());
        let id = &case["id"];
        say(&match text("row") {
            "tree" => json!({"id": id, "tree": tree_of(&doc)}),
            "read" => {
                let name = format!("Template:{}", text("call"));
                let call = doc.templates().iter().find(|one| one.title().text() == name);
                match call {
                    Some(call) => json!({"id": id, "value": call.param(text("name"))}),
                    None => json!({"id": id, "failed": "the parser found no such call"}),
                }
            }
            row => json!({"id": id, "cannot": row}),
        });
    }
}
