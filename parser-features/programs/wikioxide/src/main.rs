//! The probes of runs.py with WikiOxide: see ../../README.md. It gives lists of the calls, the links
//! and the sections of a page. Calls and headings have their places, by which one stands in another;
//! links have none, and tables and lists are only counted. Links to the web are those of the page
//! with its templates put in.

use serde_json::{json, Value};
use std::io::{stdin, stdout, BufRead, Write};
use std::sync::Arc;
use wikioxide::{
    DocumentView, ExpandOutcome, InMemoryTemplateStore, PageContext, ParsedDocument, Section, Span,
    Title, WikitextParser,
};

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

/// The addresses and labels of the links to the web, of a page and its templates.
fn weblinks_of(case: &Value, plain: &WikitextParser) -> Value {
    let store = Arc::new(InMemoryTemplateStore::new());
    for (name, text) in case["pages"].as_object().into_iter().flatten() {
        let own = name.split_once(':').map_or(name.as_str(), |(_, own)| own);
        let title = Title::parse(&format!("Template:{own}"), plain.site_config()).expect("a title");
        store.insert(title, text.as_str().expect("a text"));
    }
    let parser = WikitextParser::builder().template_source(store).build().expect("the parser");
    match parser.expand(case["text"].as_str().expect("a text"), &PageContext::default()) {
        ExpandOutcome::Complete(doc) => doc.external_links().iter()
            .map(|one| json!([one.url(), one.display()]))
            .collect(),
        ExpandOutcome::MissingTemplates(_) => panic!("templates that the page does not have"),
    }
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
            "weblinks" => json!({"id": id, "weblinks": weblinks_of(&case, &parser)}),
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
