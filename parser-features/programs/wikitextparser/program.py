"""The probes of runs.py with wikitextparser: see ../README.md."""

import importlib.metadata

import wikitextparser

from protocol import serve
from wikitextparser_tree import ROWS


def answered(answer):
    return lambda case: answer(wikitextparser.parse(case["text"]), case)


if __name__ == "__main__":
    serve(importlib.metadata.version("wikitextparser"),
          {row: (key, answered(answer)) for row, (key, answer) in ROWS.items()})
