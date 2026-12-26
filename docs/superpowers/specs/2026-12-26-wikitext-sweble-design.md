# Reading wikitext: `mediawiki4s-wikitext-sweble`

Replaced on 2026-12-26: the module was removed before any release for `mediawiki4s-wikitext`, a parser of our own ([its design](2026-12-26-wikitext-parser-design.md)).

Status: approved by the owner and built, 2026-12-26. The owner asked (2026-12-26) to reuse Sweble as it is for now, and the
integration that legacy scalawiki has.

## Why

The architecture design (decision 19) plans no parser of our own, and the metrics bot has a small one: `AuthorField`
finds the account that a file page names as its author, with regular expressions.

## What was measured

On 2026-12-26, over the texts of 41,857 file pages of Commons, the bot's own reader against the same rule on Sweble:

| | Authors found | Time |
| --- | ---: | ---: |
| `AuthorField` | 41,567 | 5 s |
| Sweble 3.1.9 | 41,574 | 26 s |

They differ on 7 pages. On those looked at, a stray `]]` in the description makes the bot's reader lose the author, so
the uploader counts. Sweble failed on no page. It takes about half a millisecond a page, which is nothing beside the
requests that bring the pages.

## The module

`mediawiki4s-wikitext-sweble` (`wikitext/`, package `wikitext`), published, of its own because Sweble brings several Java
libraries. It has what legacy scalawiki's `org.scalawiki.wikitext` has for reading, brought over with its tests:

- `SwebleParser`: `parsePage`, `findNode`, `collectNodes`, `getText`, over Sweble's own node types.
- `TemplateParser`: the templates of a page by name, each a `Template` (its name and its parameters as texts).

Sweble's types are seen in it, as in scalawiki. A document model of our own over them, which an earlier draft had, waits
until something needs it; before the first release the module can still change.

Four changes, the first three needed by the metrics bot:

- A template's name is compared as the wiki compares it: without `Template:`, `_` as a space, the first letter in either case.
- Templates inside a found template are found too. scalawiki's `collectNodes` stops at the first match.
- A parameter's value can be parsed again, since Sweble leaves the links in it as plain text; `nodesWithValues` reads a page so, at any depth.
- A parameter without a name is numbered among those without one, as on the wiki; scalawiki counted the named ones too.

Comments are dropped from a call's names and values, as the wiki drops them, and what a `<ref>` or `<poem>` holds is read too.

**Version:** the original `org.sweble.wikitext` 3.1.9, which scalawiki runs on, with the JAXB API it needs. Of scalawiki's other two arrangements
the version asked for is what Sweble brings by itself, and jsoup is not among its libraries. commons-io and commons-lang3 are
raised above the old versions that Sweble asks for. It was last
released in 2018 (<https://repo1.maven.org/maven2/org/sweble/wikitext/swc-engine/>). A maintained fork
(<https://github.com/rzo1/sweble-wikitext>) gave the same counts on the same pages, so changing to it later is a change of the
dependency and its imports.

Not now: `TableParser`, and changing a page (`SwTemplate`, `replace`). They come over with the contest tools that use them.
7 of the 41,857 pages were not printed back exactly as they were, which has to be looked at before a page is saved that way.

## In the metrics bot

`AuthorField` keeps its rule and loses its regular expressions: the first `{{Information}}`, its `author`, and in it the
first user link, user template or transcluded user page. Its specs stay. In an `{{Information}}` that is
never closed the wiki shows plain text, so it names nobody; nor does a link that is never closed, or one in `<nowiki>`. A
user template's argument is found as the wiki numbers it (`{{U|lang=de|…}}`). Known gap: after a `<nowiki>`, `<pre>` or
`<ref>` that is never closed Sweble reads nothing, while the wiki shows the tag as text, so the uploader counts there. The stored form of a file's author gets a new number, so
authors are read again, from the kept answers where they are kept.

`artist` stays unread: on Commons it is the parameter of `{{Artwork}}`, for who made the work shown, not who took the photo
(<https://commons.wikimedia.org/wiki/Template:Artwork>).

## Tests

scalawiki's `TemplateParserSpec`, the specs of `AuthorField` with the stray `]]` added, and specs of the three changes. Before
merging, the comparison over the 41,857 pages again, with every difference explained.

Done on 2026-12-26 with the module's own code: 41,574 authors against 41,567, the same 7 pages, each with one `]]` too many
before the author. No page failed. Sweble gives up on templates nested some hundreds deep; such a page names nobody.
