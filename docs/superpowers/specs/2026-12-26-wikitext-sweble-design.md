# Reading wikitext: `mediawiki4s-wikitext-sweble`

Status: draft, awaits the owner's approval.

## Why

The architecture design (decision 19) plans no parser of our own, and the metrics bot has a small one: `AuthorField`
finds the account that a file page names as its author, with regular expressions. The library should read templates
and links once, for this bot and later for the contest tools that move here from legacy scalawiki.

## What was measured

On 2026-12-26, over the texts of 41,857 file pages of Commons, the bot's own reader against the same rule on Sweble:

| | Authors found | Time |
| --- | ---: | ---: |
| `AuthorField` | 41,567 | 5 s |
| Sweble 3.1.9 | 41,574 | 26 s |
| the fork's 4.1.0 | 41,574 | 22 s |

They differ on 7 pages. On those looked at, a stray `]]` in the description makes the bot's reader lose the author,
who then counts as unknown, so the uploader counts. Sweble failed on no page. It takes about half a millisecond a page,
which is nothing beside the requests that bring the pages.

Two things that a wrapper has to know: a parameter's value comes with its links as plain text, so it has to be parsed
again; and 7 of the pages were not printed back exactly as they were.

## Which Sweble

1. **The fork `io.github.rzo1.org.sweble.wikitext`** (<https://github.com/rzo1/sweble-wikitext>), 4.1.0 of September 2026
   (<https://repo1.maven.org/maven2/io/github/rzo1/org/sweble/wikitext/swc-engine/>). Recommended: it is maintained,
   and it uses the current Jakarta XML libraries, so nothing has to be pinned by hand.
2. The original `org.sweble.wikitext`, 3.1.9, last released in 2018
   (<https://repo1.maven.org/maven2/org/sweble/wikitext/swc-engine/>). It needs `jaxb-api` added by hand.

Both gave the same answers. No type of Sweble is in the public interface, so either can be replaced.

## The module

`mediawiki4s-wikitext-sweble` (`wikitext/`, package `wikitext`), published, on `model`. A module of its own, as Sweble
brings several Java libraries.

- `Wikitext.parse(text)`: a `Document`. Text that is no valid markup is text, as on the wiki; it never fails for it.
- `Document.templates` and `links`: all of them, the nested ones too, in the page's order. `template(names*)` is the first
  template of one of the names.
- `Template`: `name` (without `Template:`, with spaces for underscores and the first letter in either case, as the
  wiki compares it), `parameters` in order, and `parameter(name)`, the last one of the name as the wiki takes it, unnamed
  ones as `1`, `2`, …
- A parameter's value: its `text`, and itself a `Document`, parsed when first asked.
- `Link`: `target` and `label` as they are written. What a target is (a namespace, another wiki) only `TitleCodec` tells.
- Comments are left out of names, targets and values.

Not now: changing a page. Legacy scalawiki sets parameters of list templates, and those tools will need it. It gets a
design of its own when they move, since a page that is not printed back exactly must not be saved. Nor tables,
rendering, and expanding templates.

## In the metrics bot

`AuthorField` keeps its rule and loses its regular expressions: the first `{{Information}}`, its `author`, and in it the
first user link, user template or transcluded user page. Its specs stay. One case changes: in an `{{Information}}` that is
never closed the wiki shows plain text, so it names nobody. No page of the 41,857 has that. The stored form of a file's
author gets a new number, so authors are read again, from the kept answers where they are kept.

`artist` stays unread: on Commons it is the parameter of `{{Artwork}}`, for who made the work shown, not who took the photo
(<https://commons.wikimedia.org/wiki/Template:Artwork>).

## Tests

The specs of `AuthorField` as they are, with the stray `]]` added. For the module: nested templates, a parameter named
twice, unnamed ones, comments, `<nowiki>`, a pipe in a link, broken markup, an empty text. Before merging, the comparison
over the 41,857 pages again, with every difference explained.
