# Decisions and known gaps of `mediawiki4s-wikitext-math`

What the module does where MediaWiki leaves a choice, where it does otherwise than the extension
[Math](https://www.mediawiki.org/wiki/Extension:Math) of MediaWiki 1.47, and what it does not have. A new decision or gap goes here. How it is checked against
MediaWiki is in [CONTRIBUTING.md](../CONTRIBUTING.md#the-wikitext-parser).

## What is written

- **The MathML is that of 1.47**, its faults included: `\left` with a sign that it does not know shows the right one on both sides, `\hskip` with something that is no
  length has `width=""`, a colour called `0` is none. A page then looks as it does on a wiki.
- **The class of `<math>`** is that of the wiki's mode: `Mode.MathJax`, as on Wikimedia's wikis, or `Mode.Native`, as MediaWiki comes, with one class more.
- `Formula.tex` gives the TeX with each argument in braces, which the attribute `forcemathmode="source"` shows.
- **Compared with articles:** [the note](../../docs/research/2026-12-31-wikitext-math.md).

## What is refused

- **Limits.** A formula over 100,000 characters, with over 200 parts within each other or over a million steps of the reader is `OverLimit`. MediaWiki has no limit of its own: PHP's
  memory and time end it. The limits are far above what articles have.
- **Errors** are those of MediaWiki: the first unknown command by its name, else `Syntax`. `Other` has the few texts that it does not translate.
- **Commands of `\intent`** are refused as MediaWiki refuses them, whose setting for them is off.

## What is not there

- **Chemistry**: `\ce` and `\pu` are `Chemistry`, where a wiki draws them (with the attribute `chem`). Without the attribute they are the error that MediaWiki gives; one with broken
  chemistry in it gets this error too, where MediaWiki may tell of its syntax.
- **Links of signs to Wikidata** (`qid`).
- The grammar takes some commands that the extension itself has no function for. They are its `merror`, "Not implemented", here too.
