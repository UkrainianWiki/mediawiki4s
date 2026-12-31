//! Answers the cases of parser-features with wikrs, by the protocol of ../README.md. It takes the
//! text of a page and nothing of its wiki. A panic of the parser ends the process, and `run.py`
//! asks the others in a new one.

use serde_json::{json, Value};
use std::io::{stdin, stdout, BufRead, Write};
use wikrs::ast::Node;

const VERSION: &str = "0.4.0";
/// All but links: headings and tables are in its tree without their places in the text, and the
/// others are not.
const LACKS: &[&str] = &[
    "template", "parameter", "tag", "comment", "heading", "includeonly", "noinclude",
    "onlyinclude", "file", "category", "language",
];

/// The targets of the links to pages. One to an address on the web is the same node.
fn links_of(nodes: &[Node]) -> Vec<Value> {
    nodes.iter()
        .flat_map(|node| match node {
            Node::Link { target, label } => {
                let own = (!target.contains("://"))
                    .then(|| json!({"kind": "link", "target": target}));
                own.into_iter().chain(links_of(label)).collect()
            }
            Node::Bold(inner) | Node::Italic(inner) | Node::Paragraph(inner)
            | Node::Heading { content: inner, .. } => links_of(inner),
            Node::List { items: some, .. } | Node::Preformatted(some) => {
                some.iter().flat_map(|one| links_of(one)).collect()
            }
            Node::Table { rows } => rows.iter().flatten().flat_map(|one| links_of(one)).collect(),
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
                json!({"id": id, "tree": links_of(&parsed.nodes), "back": null, "lacks": LACKS})
            }
            other => json!({"id": id, "cannot": other}),
        });
    }
}
