#!/usr/bin/env python3
"""Prints the CREATE VIEW statements of the local replicas (docker/replicas/views.sql).

The views are Wikimedia's own, read from the files recorded in snapshots/replicas/: the ones that
hide something from the customviews of maintain-views.yaml, and SELECT * for a table that
tables-catalog.yaml marks as public. {db} in the output stands for a wiki's database: its tables are
in {db} and the views in {db}_p.

    python3 scripts/replica-views.py > docker/replicas/views.sql
    python3 scripts/replica-views.py --self-test

Exit status: 0 done, 1 a view that the files do not have or a failed self-test, 2 a usage error.
Standard library only, Python 3.8 or newer.
"""

import re
import sys
from pathlib import Path

RECORDED = Path(__file__).resolve().parent.parent / "snapshots" / "replicas"

WANTED = [
    "page",
    "redirect",
    "user_groups",
    "categorylinks",
    "templatelinks",
    "linktarget",
    "revision",
    "revision_userindex",
    "actor",
    "actor_revision",
    "comment",
    "comment_revision",
    "change_tag",
    "change_tag_def",
    "user",
    "file",
    "filerevision",
    "filetypes",
    "page_props",
    "page_assessments",
    "page_assessments_projects",
]

KEY = re.compile(r"([A-Za-z0-9_]+):(?:\s+(.*))?$")
ANCHOR = re.compile(r"&[A-Za-z0-9_]+$")
LOG_TYPES = "allowed_logtypes"
LOG_TYPES_PLACE = "$INSERTED_EXPR$"

# What a view and an entry of its join may say. Anything else would be left out of the statement.
VIEW_KEYS = {"source", "view", "where", "join", "logging_where"}
JOIN_KEYS = {"type", "table", "condition"}

# How a value starts that YAML does not read as the plain text it looks like.
NOT_PLAIN = ("&", '"', "'", ">", "|", "[", "{", "!", "%", "@", "`")


class Unread(Exception):
    """The recorded files do not have what is wanted, or not in a form this script reads."""


class Blocks:
    """Reads the part of YAML that the customviews are written in, by its indentation: mappings,
    lists, folded texts (`>`) and plain texts of one or more lines. Anchors and aliases are left as
    they are written. Anything else is refused, since a condition cut short would show more than
    the replicas do."""

    def __init__(self, lines):
        self.lines = [line.rstrip() for line in lines]
        self.at = 0

    def peek(self):
        """The next line that is not a comment, as (indentation, text), None at the end."""
        while self.at < len(self.lines):
            text = self.lines[self.at].lstrip()
            if text and not text.startswith("#"):
                return len(self.lines[self.at]) - len(text), text
            self.at += 1
        return None

    def whole(self):
        """The value that all the lines are."""
        found = self.block()
        if self.peek():
            raise Unread(f"line {self.at + 1} of the views belongs to nothing before it")
        return found

    def block(self):
        """The value that starts at the next line."""
        indent, text = self.peek()
        if text.startswith("- "):
            return self.sequence(indent)
        if KEY.match(text):
            return self.mapping(indent)
        return self.plain(self.text(indent - 1))

    def sequence(self, indent):
        items = []
        while self.starts(indent, "- "):
            # What follows the dash is a block of its own, two columns further in.
            self.lines[self.at] = " " * (indent + 2) + self.lines[self.at][indent + 2:]
            items.append(self.block())
        return items

    def mapping(self, indent):
        found = {}
        while self.peek() and self.peek()[0] == indent and not self.starts(indent, "- "):
            key = KEY.match(self.peek()[1])
            if not key:
                raise Unread(f"line {self.at + 1} of the views is not a key")
            if key.group(1) in found:
                raise Unread(f"line {self.at + 1} of the views gives {key.group(1)} again")
            self.at += 1
            found[key.group(1)] = self.value(indent, key.group(2) or "")
        return found

    def value(self, indent, text):
        """The value of a key at `indent` that has `text` on its own line."""
        if text == ">":
            return self.plain(self.text(indent))
        if text and not ANCHOR.match(text):
            return self.plain(f"{text} {self.text(indent)}".rstrip())
        # A list may stand as far in as its key.
        if self.starts(indent, "- ") or (self.peek() and self.peek()[0] > indent):
            return self.block()
        return self.plain("")

    def plain(self, text):
        """`text`, which has to be there, read as it is written and without a comment, which would
        also hide what follows it from the server."""
        if not text or text.startswith(NOT_PLAIN) or "#" in text:
            raise Unread(f"the value before line {self.at + 1} of the views is not a plain text")
        return text

    def text(self, indent):
        """The lines further in than `indent`, joined with spaces."""
        parts = []
        while self.at < len(self.lines):
            line = self.lines[self.at]
            if line and len(line) - len(line.lstrip()) <= indent:
                break
            parts.append(line.strip())
            self.at += 1
        return " ".join(part for part in parts if part)

    def starts(self, indent, prefix):
        following = self.peek()
        return bool(following) and following[0] == indent and following[1].startswith(prefix)


def custom_views(recorded):
    """The definitions under customviews and the log types that anybody may see. What stands before
    them is a template of its own (<% … %>) and is not read."""
    lines = recorded.splitlines()
    starts = [at for at, line in enumerate(lines) if line.startswith(LOG_TYPES + ":")]
    if not starts:
        raise Unread(f"no {LOG_TYPES} in the recorded views")
    read = Blocks([""] * starts[0] + lines[starts[0]:]).whole()
    return read.get("customviews", {}), read[LOG_TYPES]


def public_tables(catalog):
    """The names of the tables marked `visibility: public`."""
    found = set()
    name = None
    for line in catalog.splitlines():
        field = re.match(r"  [- ] (name|visibility): (.*?)\s*$", line)
        if not field:
            continue
        if field.group(1) == "name":
            name = field.group(2)
        elif field.group(2) == "public":
            found.add(name)
    return found


def where_of(view, log_types):
    """The condition of a view, None when it has none. The log types go to their place in it, else
    after it."""
    where = view.get("where", "")
    if "logging_where" in view:
        if view["logging_where"] != "*" + LOG_TYPES:
            raise Unread("a logging_where other than the allowed log types")
        types = ", ".join(f"'{name}'" for name in log_types)
        condition = f"log_type IN ({types})"
        if LOG_TYPES_PLACE in where:
            where = where.replace(LOG_TYPES_PLACE, condition)
        else:
            where = f"{where} {condition}".strip()
    return where or None


def refuse_others(name, entry, known):
    unknown = sorted(set(entry) - known)
    if unknown:
        raise Unread(f"the view {name} has a key that this script does not read: {unknown[0]}")


def joined(name, join):
    """One entry of a view's join: a table, or tables joined among themselves."""
    refuse_others(name, join, JOIN_KEYS - {"type"})
    table = join["table"]
    if isinstance(table, list):
        for part in table:
            refuse_others(name, part, JOIN_KEYS)
        inner = [
            f"{part.get('type', '')} {part['table']} {part.get('condition', '')}".strip()
            for part in table
        ]
        table = f"({' '.join(inner)})"
    return f"LEFT JOIN {table} {join['condition']}"


def statement(name, custom, log_types, public):
    head = f"CREATE VIEW `{{db}}_p`.`{name}` AS"
    if name not in custom:
        if name not in public:
            raise Unread(f"no view {name}: it is neither a custom view nor a public table")
        return f"{head}\nSELECT * FROM `{name}`;\n"
    view = custom[name]
    refuse_others(name, view, VIEW_KEYS)
    sources = view["source"] if isinstance(view["source"], list) else [view["source"]]
    lines = [head, view["view"], "FROM " + ", ".join(f"`{source}`" for source in sources)]
    lines += [joined(name, join) for join in view.get("join", [])]
    where = where_of(view, log_types)
    if where:
        lines.append("WHERE " + where)
    return "\n".join(lines) + ";\n"


def recorded_views():
    return (RECORDED / "maintain-views.yaml").read_text("utf-8")


def views(wanted, recorded):
    """The statements of the wanted views, from the text of the recorded customviews."""
    custom, log_types = custom_views(recorded)
    public = public_tables((RECORDED / "tables-catalog.yaml").read_text("utf-8"))
    return [statement(name, custom, log_types, public) for name in wanted]


HEADER = """\
-- Written by scripts/replica-views.py from snapshots/replicas/; do not edit.
-- {db} stands for a wiki's database.
USE `{db}`;
"""


def self_test():
    recorded = recorded_views()

    def view_of(name, text=recorded):
        return views([name], text)[0]

    def check(what, holds):
        if not holds:
            raise Unread(f"self-test: {what}")

    check(
        "actor_revision",
        view_of("actor_revision").endswith(
            "\nselect actor_id, actor_user, actor_name\nFROM `actor`\n"
            "WHERE exists( select 1 from revision WHERE rev_actor = actor_id "
            "AND rev_deleted&4 = 0 );\n"
        ),
    )
    check(
        "linktarget",
        view_of("linktarget").endswith(
            "\nWHERE exists( select 1 from templatelinks where tl_target_id = lt_id ) "
            "or exists( select 1 from pagelinks where pl_target_id = lt_id ) "
            "or exists( select 1 from categorylinks where cl_target_id = lt_id ) "
            "or exists( select 1 from existencelinks where exl_target_id = lt_id ) "
            "or exists( select 1 from imagelinks where il_target_id = lt_id );\n"
        ),
    )
    check("a view without a condition", "WHERE" not in view_of("revision"))
    check("two sources", "\nFROM `change_tag`, `change_tag_def`\nWHERE " in view_of("change_tag"))
    check("a public table", view_of("page").endswith("\nSELECT * FROM `page`;\n"))

    comment = view_of("comment")
    check("the log types in their place", "AND log_type IN ('abusefilter', " in comment)
    check("the last log type", comment.endswith(", 'usermerge') );\n"))
    check("no place left", LOG_TYPES_PLACE not in comment)
    check(
        "the log types after a condition",
        "WHERE (log_deleted&4)=0 and log_type IN (" in view_of("logging_userindex"),
    )

    check(
        "a join",
        "\nFROM `slots`\nLEFT JOIN revision on rev_id = slot_revision_id\n"
        "LEFT JOIN archive on ar_rev_id = slot_revision_id;\n" in view_of("slots"),
    )
    check(
        "tables joined among themselves",
        "\nLEFT JOIN (slots JOIN slot_roles on (slot_role_id = role_id AND role_name = 'main') "
        "JOIN content on (slot_content_id = content_id) "
        "JOIN content_models on (content_model = model_id)) on slot_revision_id = rev_id;\n"
        in view_of("page_compat"),
    )

    def refusal(what, ask):
        try:
            ask()
        except Unread as error:
            return str(error)
        raise Unread(f"self-test: {what} is not refused")

    # A private table, and a name that is nowhere.
    for name in ["bot_passwords", "no_such_view"]:
        check(f"the name of {name}", name in refusal(name, lambda: view_of(name)))

    def changed(line, *new):
        """The recorded text with the lines `new` in place of its only line `line`."""
        check(f"one line is {line.strip()}", recorded.splitlines().count(line) == 1)
        return recorded.replace(line + "\n", "\n".join(new) + "\n")

    # A condition is given whole or not at all.
    hidden = (
        "    where: not exists( select 1 from block join block_target on bl_target=bt_id "
        "where bl_deleted=1 AND bt_user=user_id)\n"
    )
    # The view user is the first of two with this line.
    longer = recorded.replace(hidden, hidden + "      AND user_is_temp = 0\n", 1)
    check(
        "a value that goes on below its key",
        view_of("user", longer).endswith("AND bt_user=user_id) AND user_is_temp = 0;\n"),
    )
    kept = "      file_deleted&2 = 0"
    for what, text in {
        "a line that belongs to nothing": changed(kept, kept, "   AND file_id = 0"),
        "an unknown key": changed(kept, kept, "    having: x = 0"),
        "a key given twice": changed(kept, kept, "    where: file_id = 0"),
        "a quoted value": changed("    where: bl_deleted=0", '    where: "bl_deleted=0"'),
        "a key without a value": changed("    where: bl_deleted=0", "    where:"),
        "an anchor and a value": changed("    where: bl_deleted=0", "    where: &x bl_deleted=0"),
        "a comment in a folded value": changed(kept, "      # x", kept),
        "a comment in a value": changed("    where: bl_deleted=0", "    where: bl_deleted=0 # x"),
        "an unknown key of a join": changed(
            "        condition: on ar_actor = actor_id",
            "        condition: on ar_actor = actor_id",
            "        using: x",
        ),
    }.items():
        refusal(what, lambda: views(["block", "file", "archive_compat"], text))


def main(arguments):
    if arguments not in ([], ["--self-test"]):
        print("usage: scripts/replica-views.py [--self-test]", file=sys.stderr)
        return 2
    try:
        if arguments:
            self_test()
        else:
            sys.stdout.reconfigure(encoding="utf-8", newline="\n")
            print(HEADER + "\n" + "\n".join(views(WANTED, recorded_views())), end="")
    except Unread as error:
        print(f"replica-views: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
