//! The probes of runs.py with scatter-wikitext-expand: see ../../README.md. It tells where the
//! outermost calls of a page are and what those are called that it could transclude, no more.

use scatter_wikitext_expand::{ExpandHost, Transcluded, expand_for_view_mapped};
use serde_json::{Value, json};
use std::collections::HashMap;
use std::io::{BufRead, Write, stdin, stdout};

/// The pages of a probe by their names without the namespace. A template that it has not is empty,
/// since only a call of a page that is there is told.
struct Pages(HashMap<String, String>);

impl ExpandHost for Pages {
    fn transclude(&self, name: &str) -> Option<Transcluded> {
        Some(Transcluded::Found(self.0.get(name).cloned().unwrap_or_default()))
    }
}

fn say(line: &Value) {
    let mut out = stdout().lock();
    writeln!(out, "{line}").and_then(|()| out.flush()).expect("stdout");
}

fn main() {
    let mut input = stdin().lock().lines().map(|line| line.expect("stdin"));
    input.next().expect("the first line");
    say(&json!({"ready": "0.2.0"}));
    for line in input {
        let case: Value = serde_json::from_str(&line).expect("JSON");
        let (id, row) = (&case["id"], &case["row"]);
        if row != "tree" {
            say(&json!({"id": id, "cannot": row}));
            continue;
        }
        let pages = case["pages"].as_object().expect("pages").iter()
            .filter_map(|(title, text)| {
                Some((title.split_once(':')?.1.to_owned(), text.as_str()?.to_owned()))
            })
            .collect();
        let found = expand_for_view_mapped(case["text"].as_str().expect("text"), &Pages(pages));
        let tree: Vec<Value> = found.calls.iter()
            .map(|call| json!({"kind": "template", "name": call.name, "children": []}))
            .collect();
        say(&json!({"id": id, "tree": tree}));
    }
}
