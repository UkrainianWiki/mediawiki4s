"""Compares the HTML of MediaWiki's two parsers for one page. No package and no network."""

import html.parser
import re
import urllib.parse

SAME, SAME_TEXT, DIFFERS = "same", "same text", "differs"

# What Parsoid writes for editors and scripts, and not for whoever reads the page.
MARKS = re.compile(r"typeof|about|rel|resource|property|data-(mw|parsoid|file).*")
# Elements that hold such marks alone, and that no browser shows.
UNSEEN = ("link", "meta")
VOID = ("area", "br", "col", "embed", "hr", "img", "input", "source", "track", "wbr", *UNSEEN)
HIDDEN = ("style", "script")
# The ids that Parsoid gives by itself: a number in letters.
OWN_ID = re.compile(r"mw[\w-]{2,4}")
WIKI = "https://wiki.example.org"


def leads_to(address):
    """The address of a page in one form: the classic parser writes
    `/w/index.php?title=A&action=edit` and Parsoid `https://wiki.example.org/wiki/A?action=edit`."""
    found = address.removeprefix(WIKI) if address.startswith(f"{WIKI}/") else address
    found = re.sub(r"^/w/index\.php\?title=([^&]*)&", r"/wiki/\1?", found)
    path, mark, query = found.partition("?")
    return decoded(path, "%(?:2[35]|3f)") + mark + decoded(query, "%(?:2[356b]|3d)")


def decoded(text, delimiters):
    """`text` with its codes read, but for those of `delimiters`: they are not the characters
    themselves, which would divide the address."""
    kept = re.sub(delimiters, lambda code: f"%25{code[0][1:].upper()}", text, flags=re.IGNORECASE)
    return urllib.parse.unquote(kept)


def attributes(attrs, ids):
    """Those that count, in one order. An id like Parsoid's own counts when it is one of `ids`."""
    kept = {key: value or "" for key, value in attrs if not MARKS.fullmatch(key)}
    if "id" in kept and OWN_ID.fullmatch(kept["id"]) and kept["id"] not in ids:
        del kept["id"]
    if "href" in kept:
        kept["href"] = leads_to(kept["href"])
    if "style" in kept:
        kept["style"] = kept["style"].rstrip("; ")
    return sorted(kept.items())


class Shown(html.parser.HTMLParser):
    """The elements of a page with their attributes, and its text, without Parsoid's marks. `ids`
    are those of the classic page."""

    def __init__(self, text, ids):
        super().__init__(convert_charrefs=True)
        self.ids, self.parts, self.words, self.open = ids, [], [], []
        self.feed(text)
        self.close()

    def handle_starttag(self, tag, attrs):
        kept = attributes(attrs, self.ids)
        # A section, and a <span> of marks alone, only hold what a reader sees.
        is_mark = tag in UNSEEN or tag == "section" or (tag == "span" and not kept)
        if not is_mark:
            self.parts.append((tag, *kept))
        if tag not in VOID:
            self.open.append((tag, is_mark))

    def handle_endtag(self, tag):
        while tag not in VOID and any(name == tag for name, _ in self.open):
            name, is_mark = self.open.pop()
            if not is_mark:
                self.parts.append(f"/{name}")
            if name == tag:
                break

    def handle_data(self, data):
        words = re.sub(r"\s+", "", data)
        if words:
            if self.parts and self.parts[-1][0] == "":
                self.parts[-1] = ("", self.parts[-1][1] + words)
            else:
                self.parts.append(("", words))
            if not any(name in HIDDEN for name, _ in self.open):
                self.words.append(words)


def compared(classic, parsoid):
    """Whether two pages have the same elements and text, the same text alone, or neither. Spaces
    do not count."""
    ids = set(re.findall(r'\bid="([^"]*)"', classic))
    one, other = Shown(classic, ids), Shown(parsoid, ids)
    if one.parts == other.parts:
        return SAME
    return SAME_TEXT if "".join(one.words) == "".join(other.words) else DIFFERS
