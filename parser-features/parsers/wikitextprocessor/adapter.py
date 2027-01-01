"""Answers the cases of parser-features with wikitextprocessor, by the protocol of ../README.md."""

import json
import os
import re
import sys
import tempfile
import traceback

from wikitextprocessor import Wtp
from wikitextprocessor.dumpparser import add_default_templates
from wikitextprocessor.wikihtml import ALLOWED_HTML_TAGS
from wikitextprocessor.parserfns import PARSER_FUNCTIONS

VERSION = "76598f8"

DATE_TIME = "http://www.w3.org/2001/XMLSchema#dateTime"
DECIMAL = "http://www.w3.org/2001/XMLSchema#decimal"
POINT = "http://www.opengis.net/ont/geosparql#wktLiteral"
ENTITY = "http://www.wikidata.org/entity/"
# The namespace of the texts of the interface.
MESSAGES = 8

# What the parser tells of a function that it does not have.
NOT_THERE = re.compile(r"unimplemented parserfn (.*)|unrecognized parser function '(.*)'")


class Answer:
    def __init__(self, ok, value, text=""):
        self.ok, self.value, self.text = ok, value, text

    def json(self):
        return self.value


class NoWikidata:
    """Stands where the parser would ask Wikidata over the network, and answers at once what
    Wikidata does for what it does not have. What it has is in the parser's own tables."""

    def __init__(self):
        self.asked = []

    def get(self, address, params=None):
        self.asked.append(address)
        if params is None:
            return Answer(False, {}, "Not Found")
        query = params["query"]
        item = re.search(r"VALUES \?item \{ wd:([^\s}]*) \}", query)
        if item and not re.fullmatch(r"[QPL]\d+", item[1]):
            return Answer(False, {}, "Lexical error")
        found = []
        if item and query.split()[:3] == ["SELECT", "?itemLabel", "?itemDescription"]:
            # The label service gives the id where there is no label.
            found = [{"itemLabel": {"value": item[1]}}]
        return Answer(True, {"results": {"bindings": found}})


class Wiki:
    """What the parser is told of the wiki, from its siteinfo."""

    def __init__(self, site):
        query = site["query"]
        self.language = query["general"]["lang"]
        self.namespaces = {int(id_): one for id_, one in query["namespaces"].items()}
        self.ids = {name.lower(): id_ for id_, one in self.namespaces.items()
                    for name in (one["name"], one.get("canonical", "")) if name}
        self.other_names = {}
        for one in query["namespacealiases"]:
            self.ids[one["alias"].lower()] = one["id"]
            self.other_names.setdefault(one["id"], []).append(one["alias"])
        self.interwiki = query["interwikimap"]
        self.tags = {tag.strip("<>") for tag in query["extensiontags"]}
        self.aliases, self.names = {}, {}
        for word in query["magicwords"]:
            own = next((name for name in (f"#{alias.lower()}" for alias in word["aliases"])
                        if name in PARSER_FUNCTIONS), None)
            for alias in word["aliases"]:
                called = alias.lower().replace("_", " ").strip("#:")
                self.names[called] = word["name"]
                if own and f"#{called}" not in PARSER_FUNCTIONS:
                    self.aliases[f"#{called}"] = own
        # The parser looks for a message as for any page: with spaces and a capital first.
        self.messages = {
            f"{self.namespaces[MESSAGES]['name']}:{key[:1].upper()}{key[1:].replace('_', ' ')}": text
            for key, text in site["messages"].items()}
        words = next(word["aliases"] for word in query["magicwords"] if word["name"] == "redirect")
        self.redirect = re.compile(
            rf"\s*(?:{'|'.join(map(re.escape, words))})\s*:?\s*\[\[:?([^\]|#]+)", re.IGNORECASE)

    def namespace(self, title):
        prefix, colon, _ = title.partition(":")
        return self.ids.get(prefix.lower(), 0) if colon else 0

    def told(self, wtp):
        """Gives the parser this wiki's names of namespaces, which it has of Wikipedia."""
        for data in wtp.NAMESPACE_DATA.values():
            one = self.namespaces.get(data["id"])
            if one and data["id"]:
                data["name"] = one["name"]
                data["aliases"] = list({*data["aliases"], *self.other_names.get(data["id"], [])})
        wtp.LOCAL_NS_NAME_BY_ID = {one["id"]: one["name"] for one in wtp.NAMESPACE_DATA.values()}
        wtp.NS_ID_BY_LOCAL_NAME = {one["name"]: one["id"] for one in wtp.NAMESPACE_DATA.values()}

    def model(self, title, id_):
        if self.namespaces.get(id_, {}).get("canonical") == "Module":
            return "json" if title.endswith(".json") else \
                "css" if title.endswith(".css") else \
                "wikitext" if title.endswith(("/doc", "/документація")) else "Scribunto"
        return "wikitext"


def in_language(texts, language):
    """A label as Wikidata's query service gives it: in the language, else in English."""
    return next((texts[code]["value"] for code in (language, "en") if code in texts), "")


def queried(snak):
    """The value of a statement and its type as Wikidata's query service gives them."""
    value, kind = snak["datavalue"]["value"], snak.get("datatype")
    if isinstance(value, str):
        return (f"http://commons.wikimedia.org/wiki/Special:FilePath/{value}"
                if kind == "commonsMedia" else value), None
    if "id" in value or "numeric-id" in value:
        return ENTITY + value.get("id", f"Q{value.get('numeric-id')}"), None
    if "time" in value:
        return value["time"].removeprefix("+").replace("-00", "-01"), DATE_TIME
    if "amount" in value:
        return value["amount"].removeprefix("+"), DECIMAL
    if "latitude" in value:
        return f"Point({value['longitude']} {value['latitude']})", POINT
    return value.get("text", ""), None


def best(statements):
    """The first statement with a value of the best rank that is there."""
    for rank in ("preferred", "normal"):
        some = [one for one in statements if one["rank"] == rank]
        if some:
            return next((one["mainsnak"] for one in some
                         if one["mainsnak"]["snaktype"] == "value"
                         and "datavalue" in one["mainsnak"]), None)
    return None


def fill(wtp, entities, language):
    """The parser's tables of Wikidata, as its own questions to Wikidata would fill them."""
    by_id = {one["id"]: one for one in entities}
    db = wtp.db_conn

    def item(id_, one):
        db.execute("INSERT OR REPLACE INTO wikidata_items VALUES (?, ?, ?, ?)", (
            id_, in_language(one.get("labels") or {}, language) or id_,
            in_language(one.get("descriptions") or {}, language),
            json.dumps({**one, "schemaVersion": 2}, ensure_ascii=False)))

    properties = [one for one in entities if one.get("type") == "property"]
    for one in properties:
        db.execute("INSERT INTO wikidata_properties VALUES (?, ?, ?)",
                   (one["id"], in_language(one.get("labels") or {}, language), None))
    types = {}
    for one in entities:
        target = one
        while target and "redirect" in target:
            target = by_id.get(target["redirect"])
        if not target:
            continue
        item(one["id"], target)
        claims = target.get("claims") or {}
        for property_, statements in claims.items():
            snak = best(statements)
            if snak and property_ in by_id:
                value, kind = queried(snak)
                types[property_] = kind
                db.execute("INSERT INTO wikidata_property_values VALUES (?, ?, ?)",
                           (value, one["id"], property_))
        for site, link in (target.get("sitelinks") or {}).items():
            if target is one:
                own = [""] if site == f"{language}wiki" else []
                for name in [site, *own]:
                    db.execute("INSERT OR IGNORE INTO wiki_articles VALUES (?, ?, ?)",
                               (link["title"], name, one["id"]))
    for property_, kind in types.items():
        db.execute("UPDATE wikidata_properties SET datatype = ? WHERE id = ?", (kind, property_))


def answer(wiki, entities, case):
    with tempfile.TemporaryDirectory() as folder:
        wtp = Wtp(db_path=os.path.join(folder, "pages.db"), lang_code=wiki.language,
                  project="wikipedia", parser_function_aliases=wiki.aliases, quiet=True,
                  quiet_output=True, extension_tags={
                      tag: {"parents": ["phrasing"], "content": ["phrasing"]}
                      for tag in wiki.tags if tag not in ALLOWED_HTML_TAGS})
        try:
            wiki.told(wtp)
            wtp.wikidata_session = NoWikidata()
            wtp.db_conn.execute("CREATE TABLE IF NOT EXISTS interwiki_maps (prefix TEXT PRIMARY "
                                "KEY, url TEXT, protorel INTEGER, local INTEGER)")
            wtp.db_conn.executemany("INSERT INTO interwiki_maps VALUES (?, ?, ?, ?)", [
                (one["prefix"], one["url"], one.get("protorel", False), one.get("local", False))
                for one in wiki.interwiki])
            for title, text in wiki.messages.items():
                wtp.add_page(title, MESSAGES, body=text)
            for title, text in case["pages"].items():
                id_ = wiki.namespace(title)
                target = wiki.redirect.match(text)
                wtp.add_page(title, id_, body=None if target else text,
                             redirect_to=target[1].strip() if target else None,
                             model=wiki.model(title, id_))
            add_default_templates(wtp)
            fill(wtp, entities, wiki.language)
            wtp.db_conn.commit()
            wtp.start_page(case["title"])
            text = wtp.node_to_html(wtp.parse(case["text"])) if case["want"] == "html" \
                else wtp.expand(case["text"])
            told = [one["msg"] for one in wtp.errors]
            missing = [match[1] or match[2] for match in map(NOT_THERE.match, told) if match]
            return {
                case["want"]: text,
                "lacks": sorted({wiki.names.get(name.lower().lstrip("#"), name.lower())
                                 for name in missing}),
                "told": [one[:300] for one in told],
                "network": sorted(set(wtp.wikidata_session.asked)),
            }
        finally:
            wtp.db_conn.close()


def is_ours(error):
    """Whether this adapter threw, and not the parser: the last code that is not of Python itself
    or of a package but the parser's."""
    files = [frame.filename for frame in traceback.extract_tb(error.__traceback__)]
    own = [file for file in files if file == __file__ or "/wikitextprocessor/" in file]
    return own[-1:] == [__file__]


def main():
    # The parser prints; only answers go to where they are read from.
    out = os.fdopen(os.dup(1), "w", encoding="utf-8")
    os.dup2(2, 1)

    def say(**line):
        out.write(json.dumps(line) + "\n")
        out.flush()
    first = json.loads(sys.stdin.readline())
    wiki = Wiki(first["site"])
    say(ready=VERSION)
    for line in sys.stdin:
        case = json.loads(line)
        try:
            say(id=case["id"], **answer(wiki, first["entities"], case))
        except Exception as error:  # noqa: BLE001: any error of the parser is its answer
            traceback.print_exc()
            say(id=case["id"], failed=f"{type(error).__name__}: {error}"[:300],
                **({"by": "adapter"} if is_ours(error) else {}))


if __name__ == "__main__":
    main()
