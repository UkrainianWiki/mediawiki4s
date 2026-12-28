# Decisions and known gaps of `mediawiki4s-wikitext-html`

What the module does where MediaWiki leaves a choice, where it does otherwise than MediaWiki 1.47, and what it does not have. A new decision or gap goes
here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../../CONTRIBUTING.md#the-wikitext-parser).

## The repair of badly nested tags (`html.tidy`)

- **It is ours, not a library's.** MediaWiki leaves codes of characters as they are written, and wraps loose text in paragraphs while the tree is still being
  changed. A library that gives a finished tree offers neither.
- **It knows the tags that a page can have.** Left out are forms, frames, scripts, `<template>`, `<select>`, `<col>` and `<colgroup>`, which the filter of
  tags does not let through, and the insides of `<svg>` and `<math>`, which only extensions write. They are read as unknown tags.
- **Whether an element of some name is open** is known by counts and not by a search, so that no page can make the repair slow by opening many.
- **Formatted text that is never closed begins again in every paragraph**, by the rules of HTML 5, so a page of 1 MB can ask for hundreds of millions of
  elements. The repair makes 200,000 of them by itself at most, and then leaves the text unformatted. MediaWiki has no such limit and runs out of memory.

## The filter of tags (`TagFilter`)

- **Its lists are copied from MediaWiki 1.47**: the tags and attributes that `Sanitizer` lets through. A wiki cannot add to them here, as an extension can
  in MediaWiki.
- **An attribute `data-…` with a Cyrillic `м` or `п` in its name is taken out**, as in MediaWiki, which looks for the wide `＿` (U+FF3F) byte by byte and
  so meets its bytes in other letters.
- **`attr(` many times in one style** is looked at in one pass. MediaWiki's search gives up on such a style and calls it insecure; here it is insecure only
  when it holds what is looked for.

## Tables, lists, headings and the rest of a page

- **Each step is a class of its own, in MediaWiki's order**, and can be compared alone (`PassSpec`). `PageRun` puts them together.
- **A heading is found in the expanded text.** MediaWiki also marks, before templates are put in, the headings that it sees there, and goes by the mark in
  a few pages that nobody writes on purpose: `={{A}}=`, where the template itself begins with `=`, gets another level here; and a heading inside an
  `<h2>` that was never closed keeps a blank before its text that MediaWiki leaves out when a template or an open `-{` hid the heading from it. Of 100,000
  random pages 18 differ, all by this.
- **The place of the contents box is left out of the HTML**, as is the box; the headings are given as data, with their names.
- **A tag of an extension that is not here** (`<gallery>`, `<ref>`) shows what the page has in it, as text, in `<span class="mw4s-unsupported">`.
- **Tags set aside are put back 20 deep and up to 5,000,000 bytes**, as in MediaWiki; beyond that its error message stands there.
