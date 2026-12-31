"""What the programs in Python share: lines of JSON in and out, as README.md has it."""

import json
import os
import sys
import traceback


class NotFound(Exception):
    """The parser has no such call in the page, which is its answer and no fault of the program."""


def first(some):
    """The first of what a parser found."""
    for one in some:
        return one
    raise NotFound("the parser found no such call")


def is_ours(error):
    """Whether the program threw, and not the parser."""
    if isinstance(error, NotFound):
        return False
    return os.path.dirname(traceback.extract_tb(error.__traceback__)[-1].filename) == \
        os.path.dirname(os.path.abspath(__file__))


def serve(version, rows):
    """Answers each line. `rows` has for a row of the probes the key of its answer and a function of
    the case that gives it; the parser has nothing to call for the others."""
    # A parser may print; only answers go to where they are read from.
    out = os.fdopen(os.dup(1), "w", encoding="utf-8")
    os.dup2(2, 1)

    def say(line):
        out.write(json.dumps(line) + "\n")
        out.flush()
    sys.stdin.readline()
    say({"ready": version})
    for line in sys.stdin:
        case = json.loads(line)
        answer = {"id": case["id"]}
        if case["row"] not in rows:
            say({**answer, "cannot": case["row"]})
            continue
        key, answered = rows[case["row"]]
        try:
            answer[key] = answered(case)
        except Exception as error:  # noqa: BLE001: any error of the parser is its answer
            traceback.print_exc()
            answer["failed"] = f"{type(error).__name__}: {error}"[:300]
            if is_ours(error):
                answer["by"] = "program"
        say(answer)
