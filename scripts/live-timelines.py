#!/usr/bin/env python3
"""Asks uk.wikipedia how it shows <timeline>: its extension is newer than that of MediaWiki 1.47.

    scripts/live-timelines.py {cases.jsonl} {out.jsonl}

From lines {"id","text"}, made-up texts only, to the same with "html", what action=parse gives (nothing is saved on
the wiki), and "files": for each timeline of it whether there is a picture and what its file of areas has, null
without one. One request at a time, a second apart. See wikitext/CONTRIBUTING.md, "The wikitext parser".
"""
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

API = "https://uk.wikipedia.org/w/api.php"
UPLOADS = "https://upload.wikimedia.org/wikipedia/uk/timeline/"
AGENT = "mediawiki4s (https://github.com/UkrainianWiki/mediawiki4s)"
PAUSE_SECONDS = 1
MOST_BYTES = 5_000_000


def ask(address, method="GET", data=None):
    """The body, or None when there is no such file."""
    time.sleep(PAUSE_SECONDS)
    request = urllib.request.Request(address, data=data, method=method, headers={"User-Agent": AGENT})
    try:
        with urllib.request.urlopen(request, timeout=60) as answer:
            return answer.read(MOST_BYTES).decode("utf-8")
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return None
        raise


def shown(text):
    asked = {
        "action": "parse",
        "format": "json",
        "formatversion": 2,
        "contentmodel": "wikitext",
        "title": "Приклад",
        "prop": "text",
        "wrapoutputclass": "",
        "disablelimitreport": 1,
        "text": text,
    }
    return json.loads(ask(API, "POST", urllib.parse.urlencode(asked).encode()))["parse"]["text"]


def answered(case):
    html = shown(case["text"])
    names = dict.fromkeys(re.findall(r"/timeline/([0-9a-z]{31})\.svg", html))
    files = {}
    for name in names:
        drawn = ask(f"{UPLOADS}{name}.svg", "HEAD") is not None
        files[name] = {"drawn": drawn, "areas": ask(f"{UPLOADS}{name}.map")}
    return {"id": case["id"], "text": case["text"], "html": html, "files": files}


def main(source, target):
    with open(source, encoding="utf-8") as lines:
        cases = [json.loads(line) for line in lines if line.strip()]
    answers = [json.dumps(answered(case), ensure_ascii=False, separators=(",", ":")) for case in cases]
    with open(target, "w", encoding="utf-8") as out:
        out.write("\n".join(answers) + "\n")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
