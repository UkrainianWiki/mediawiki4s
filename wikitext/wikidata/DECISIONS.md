# Decisions and known gaps of `mediawiki4s-wikitext-wikidata`

What the module does where MediaWiki leaves a choice, where it does otherwise than MediaWiki 1.47 with Wikibase, and what it does not have. A new
decision or gap goes here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../../CONTRIBUTING.md#the-wikitext-parser).

## Ids

- An id is one that Wikibase takes: `Q42` or `q42`, and neither with blanks around it, zeros before the number nor a number over 2147483647.
- **Lexemes and media files** (`L7`, `M5`) have no id here. Whether a wiki takes them goes by its extensions.

## The source of the entities

- A source that does not know about an entity leaves it out, and the call stays as it is written with the problem `ItemNotKnown`. It never looks as if there were
  none.
- A source may have the labels and descriptions of entities apart from the whole ones (`EntitySource.terms`): a page reads the names of far more than it reads
  whole. Without that they are read from the whole entity, once a page, and so are the pages of an item. This counts as work of the modules, a step a letter,
  where MediaWiki has tables for both: a page may take the names of about a thousand million letters of entities.
- A text that is no entity is as an entity that the source does not know about, and `entityExists` alone does not look into it.
- A text given to `EntitySource.of` that is no entity is refused at once, and not taken for a missing one.

## What modules get

- **Values as text** (`renderSnak`, `formatValue`, `renderSnaks`, `formatValues`, `formatPropertyValues`, `formatStatements`) are not here yet: the call
  stays as it is written with the problem `NoLuaFunction`, which names the function. `suites/wikibase.tsv` lists Wikibase's own tests that wait for them.
- **A page may read so many entities whole** as `WikidataSettings.entitiesOfPage` says, 500 on Wikimedia's wikis and 400 on Commons. One more ends the module, and no `pcall`
  catches it. Labels, pages of an item, their badges, looking for a referenced entity and whether there is an item do not count, as in Wikibase. The notice of it has `{{WBREPONAME}}`, which is not
  here, so such a call stays as it is written, with that problem.
- **A merged item** is read where it was merged into, one step only: of an item merged into a merged one there is nothing. The page uses both.
- **Languages with several scripts** (Chinese, Serbian, Kazakh): MediaWiki makes a label in one script of that in another. Here such a call stays as it is
  written with the problem `NoLanguage`; a label that is there in the very language asked is given.
- By a code that MediaWiki has replaced (`be-x-old`, `simple`) no label is found, not even one that an entity has under it, as there.
- **The order of properties** is that of the wiki's page `MediaWiki:Wikibase-SortedProperties`. Without it Wikimedia's wikis take Wikidata's page. That is
  not asked for here: the order is `nil`, with the problem `MessageNotKnown`.
- The counting of calls for Wikimedia's statistics does nothing.
- A wiki whose modules may read the item of their own page alone (`allowArbitraryDataAccess` off) is not there: on Wikimedia's wikis they may read all.
