"""The probes of runs.py with WikiExtractor: see ../README.md. It keeps no tree. These are the
functions by which it finds the calls of a text and cuts them, in the order that it calls them."""

from wikiextractor.extract import Extractor, findMatchingBraces, splitParts
from wikiextractor.WikiExtractor import __version__

from protocol import first, serve


def read(case):
    extractor = Extractor("0", "", "", case["title"], [])
    text = case["text"]
    calls = (splitParts(text[start + 2:end - 2]) for start, end in findMatchingBraces(text, 2))
    call = first(parts for parts in calls if parts[0].strip() == case["call"])
    return extractor.templateParams(call[1:], expand=False).get(case["name"])


if __name__ == "__main__":
    serve(f"{__version__}-eeaae04", {"read": ("value", read)})
