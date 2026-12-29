# What our wikitext modules support

This folder makes [docs/parser-features.md](../docs/parser-features.md): every tag, parser function, variable and switch that Wikimedia's wikis have, and whether our modules have it. It is outside the sbt build.
The [design](../docs/superpowers/specs/2026-12-29-parser-features-design.md) says why, and the [plan](../docs/superpowers/plans/2026-12-29-parser-features-gaps.md) what comes next.

MediaWiki decides. Nothing here is written by hand but the list of wikis, the made-up cases and the scripts.

| | What it is | Made by |
| --- | --- | --- |
| `wikis.tsv` | the wikis, and why each is there | hand |
| `siteinfo/{wiki}.json` | what a wiki tells of itself: its names, their words, its namespaces | `names.py` |
| `names.json` | the names of all of them, and which wikis have each | `names.py` |

## Making it again

The scripts need Python 3.9 or newer and no package. `-I` keeps Python from loading code out of the folder that it stands in.

```bash
python3 -I parser-features/names.py            # asks the wikis, 5 s apart: new names
python3 -I parser-features/names.py --check    # no network: is names.json that of siteinfo/?
python3 -I -m unittest discover parser-features/tests
```

A wiki that does not answer stops `names.py`, and nothing is written.

A name of a group that `names.py` does not know goes to "Other", and the script tells it. A Wikimedia wiki may have a tag under a word of its own language: `קטע` is the Hebrew `section`, `abschnitt` the German one.
