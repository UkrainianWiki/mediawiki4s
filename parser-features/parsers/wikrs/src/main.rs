//! Answers the cases of parser-features with wikrs, by the protocol of ../README.md. It takes the
//! text of a page and nothing of its wiki. A panic of the parser ends the process, and `run.py`
//! asks the others in a new one.

use serde_json::{json, Value};
use std::io::{stdin, stdout, BufRead, Write};

const VERSION: &str = "0.4.0";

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
        say(&match case["want"].as_str().expect("want") {
            "plain" => {
                let parsed = wikrs::parser::parse(case["text"].as_str().expect("text"));
                let told: Vec<&str> = parsed.diagnostics.iter().map(|one| one.code).collect();
                json!({"id": id, "plain": wikrs::render::plain(&parsed.nodes), "told": told})
            }
            other => json!({"id": id, "cannot": other}),
        });
    }
}
