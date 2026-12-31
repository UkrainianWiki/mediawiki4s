//! Answers the cases of parser-features with wikrs, by the protocol of ../README.md. It takes the
//! text of a page and nothing of its wiki. A panic of the parser ends the process, and `run.py`
//! asks the others in a new one.

use serde_json::{json, Value};
use std::io::{stdin, stdout, BufRead, Write};
use wikrs::ast::Node;

const VERSION: &str = "0.4.0";
/// What its tree does not have, or, of links to other languages, has as any other link. It leaves
/// files and categories out, which is an answer.
const LACKS: &[&str] = &[
    "template", "parameter", "tag", "comment", "includeonly", "noinclude", "onlyinclude",
    "language",
];

/// Whether a link leads to an address: its node is that of a link to a page, and the parser takes
/// for an address what begins with one of these.
fn is_address(target: &str) -> bool {
    ["http://", "https://", "ftp://", "mailto:", "//"].iter().any(|one| target.starts_with(one))
}

/// The links to pages and the headings, of which it tells no places. A link to an address on the
/// web is the same node, and the title of a heading is there as nodes only, so its words are given.
fn elements_of(nodes: &[Node]) -> Vec<Value> {
    nodes.iter()
        .flat_map(|node| match node {
            Node::Link { target, label } => {
                let own = (!is_address(target))
                    .then(|| json!({"kind": "link", "target": target}));
                own.into_iter().chain(elements_of(label)).collect()
            }
            Node::Heading { level, content } => {
                let title = wikrs::render::plain(content);
                let own = json!({"kind": "heading", "level": level, "title": title.trim()});
                std::iter::once(own).chain(elements_of(content)).collect()
            }
            Node::Bold(inner) | Node::Italic(inner) | Node::Paragraph(inner) => elements_of(inner),
            Node::List { items: some, .. } | Node::Preformatted(some) => {
                some.iter().flat_map(|one| elements_of(one)).collect()
            }
            Node::Table { rows } => {
                rows.iter().flatten().flat_map(|one| elements_of(one)).collect()
            }
            Node::Text(_) | Node::Unsupported(_) => vec![],
        })
        .collect()
}

fn say(line: &Value) {
    let mut out = stdout().lock();
    writeln!(out, "{line}").and_then(|()| out.flush()).expect("stdout");
}

fn main() {
    let mut input = stdin().lock().lines().map(|line| line.expect("stdin"));
    input.next().expect("the wiki");
    say(&json!({"ready": VERSION}));
    for line in input {
        let case: Value = serde_json::from_str(&line).expect("JSON");
        let id = &case["id"];
        let parsed = wikrs::parser::parse(case["text"].as_str().expect("text"));
        say(&match case["want"].as_str().expect("want") {
            "plain" => {
                let told: Vec<&str> = parsed.diagnostics.iter().map(|one| one.code).collect();
                json!({"id": id, "plain": wikrs::render::plain(&parsed.nodes), "told": told})
            }
            "tree" => {
                json!({"id": id, "tree": elements_of(&parsed.nodes), "back": null, "lacks": LACKS})
            }
            other => json!({"id": id, "cannot": other}),
        });
    }
}
