# Decisions and known gaps of `mediawiki4s-wikitext-wikidata`

What the module does where MediaWiki leaves a choice, where it does otherwise than MediaWiki 1.47 with Wikibase, and what it does not have. A new
decision or gap goes here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../../CONTRIBUTING.md#the-wikitext-parser).

## Ids

- An id is one that Wikibase takes: `Q42` or `q42`, and neither with blanks around it, zeros before the number nor a number over 2147483647.
- **Lexemes and media files** (`L7`, `M5`) have no id here. Whether a wiki takes them goes by its extensions.

## The source of the entities

- A source that does not know about an entity leaves it out, and the call stays as it is written with the problem `ItemNotKnown`. It never looks as if there were
  none.
- The labels and descriptions of many entities are one question (`EntitySource.terms`), apart from whole entities: a page reads the names of far more than
  it reads whole.
- A text given to `EntitySource.of` that is no entity is refused at once, and not taken for a missing one.
