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
