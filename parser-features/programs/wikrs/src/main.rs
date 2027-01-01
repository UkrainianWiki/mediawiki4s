//! The probes of runs.py with wikrs: see ../../README.md. It reads a page into a tree of nodes, which
//! has no calls of templates and tells no places in the text.

use serde_json::{json, Value};
use std::io::{stdin, stdout, BufRead, Write};
use wikrs::ast::Node;
use wikrs::render::plain;

/// Whether a link leads to an address: its node is that of a link to a page, and the parser takes
/// for an address what begins with one of these.
fn is_address(target: &str) -> bool {
    ["http://", "https://", "ftp://", "mailto:", "//"].iter().any(|one| target.starts_with(one))
}

/// What is found of the page, in the order of the text.
#[derive(Default)]
struct Found {
    tree: Vec<Value>,
    tables: Vec<Value>,
    lists: Vec<Value>,
    weblinks: Vec<Value>,
    emphasis: Vec<Value>,
}

impl Found {
    /// Reads nodes that stand in `depth` lists, and gives their elements.
    fn walk(&mut self, nodes: &[Node], depth: usize) -> Vec<Value> {
        nodes.iter().flat_map(|node| self.read(node, depth)).collect()
    }

    fn read(&mut self, node: &Node, depth: usize) -> Vec<Value> {
        let element = |kind: &str, name: Value, children: Vec<Value>| {
            vec![json!({"kind": kind, "name": name, "children": children})]
        };
        match node {
            Node::Text(_) | Node::Unsupported(_) => vec![],
            Node::Bold(inner) => {
                self.emphasis.push(json!(["bold", plain(inner)]));
                element("bold", Value::Null, self.walk(inner, depth))
            }
            Node::Italic(inner) => {
                self.emphasis.push(json!(["italic", plain(inner)]));
                self.walk(inner, depth)
            }
            Node::Paragraph(inner) => self.walk(inner, depth),
            Node::Link { target, label } if is_address(target) => {
                // Without a label, the node has the address as one.
                let words = plain(label);
                self.weblinks.push(json!([target, (words != target.as_ref()).then_some(words)]));
                self.walk(label, depth)
            }
            Node::Link { target, label } => element("link", json!(target), self.walk(label, depth)),
            Node::Heading { level, content } => {
                element("heading", json!(level.to_string()), self.walk(content, depth))
            }
            Node::Preformatted(lines) => {
                lines.iter().flat_map(|line| self.walk(line, depth)).collect()
            }
            Node::List { ordered, items } => {
                let mut inside = vec![];
                for item in items {
                    let own: Vec<Node> = item.iter()
                        .filter(|one| !matches!(one, Node::List { .. })).cloned().collect();
                    let kind = if *ordered { "ol" } else { "ul" };
                    self.lists.push(json!([kind, depth + 1, plain(&own)]));
                    inside.extend(self.walk(item, depth + 1));
                }
                inside
            }
            Node::Table { rows } => {
                let cells: Vec<Vec<String>> =
                    rows.iter().map(|row| row.iter().map(|cell| plain(cell)).collect()).collect();
                self.tables.push(json!(cells));
                let inside = rows.iter().flatten()
                    .flat_map(|cell| self.walk(cell, depth)).collect();
                element("table", Value::Null, inside)
            }
        }
    }
}

fn say(line: &Value) {
    let mut out = stdout().lock();
    writeln!(out, "{line}").and_then(|()| out.flush()).expect("stdout");
}

fn main() {
    let mut input = stdin().lock().lines().map(|line| line.expect("stdin"));
    input.next().expect("the first line");
    say(&json!({"ready": "0.4.0"}));
    for line in input {
        let case: Value = serde_json::from_str(&line).expect("JSON");
        let parsed = wikrs::parser::parse(case["text"].as_str().expect("text"));
        let mut found = Found::default();
        found.tree = found.walk(&parsed.nodes, 0);
        let id = &case["id"];
        say(&match case["row"].as_str().expect("a row") {
            "tree" => json!({"id": id, "tree": found.tree}),
            "tables" => json!({"id": id, "tables": found.tables}),
            "lists" => json!({"id": id, "lists": found.lists}),
            "weblinks" => json!({"id": id, "weblinks": found.weblinks}),
            "emphasis" => json!({"id": id, "emphasis": found.emphasis}),
            row => json!({"id": id, "cannot": row}),
        });
    }
}
