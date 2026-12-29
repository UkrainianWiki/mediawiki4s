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

<<<<<<< HEAD
- **A page may read so many entities whole** as `WikidataSettings.entitiesOfPage` says, 500 on Wikimedia's wikis and 400 on Commons. One more ends the module, and no `pcall`
  catches it. Labels, pages of an item, their badges, looking for a referenced entity and whether there is an item do not count, as in Wikibase. `{{#property:}}` or
  `{{#statements:}}` of one more shows Wikibase's error in its place.
=======
- **Values in the rich form** (`{{#statements:}}`, `formatValue`, `formatValues`, `formatStatements`: with links and `<span>` elements) are not here yet: the
  call stays as it is written with the problem `NoFunction` or `NoLuaFunction`. `suites/wikibase.tsv` lists Wikibase's own tests that wait for them.
- **A page may read so many entities whole** as `WikidataSettings.entitiesOfPage` says, 500 on Wikimedia's wikis and 400 on Commons. One more ends the module, and no `pcall`
  catches it. Labels, pages of an item, their badges, looking for a referenced entity and whether there is an item do not count, as in Wikibase. `{{#property:}}`
  of one more shows Wikibase's error in its place.
>>>>>>> origin/main
- **A merged item** is read where it was merged into, one step only: of an item merged into a merged one there is nothing. The page uses both.
- **Languages with several scripts** (Chinese, Serbian, Kazakh): MediaWiki makes a label in one script of that in another. Here such a call stays as it is
  written with the problem `NoLanguage`; a label that is there in the very language asked is given.
- By a code that MediaWiki has replaced (`be-x-old`, `simple`) no label is found, not even one that an entity has under it, as there.
- **The order of properties** is that of the wiki's page `MediaWiki:Wikibase-SortedProperties`. Without it Wikimedia's wikis take Wikidata's page. That is
  not asked for here: the order is `nil`, with the problem `MessageNotKnown`.
- The counting of calls for Wikimedia's statistics does nothing.
- A wiki whose modules may read the item of their own page alone (`allowArbitraryDataAccess` off) is not there: on Wikimedia's wikis they may read all.

## Values as text

- **The type of a value** is the one that its statement has (`datatype`), and only without it that of the property. Wikibase always asks the property. The two
  differ only in a snak that a module has changed.
- **A type that is not known here** (lexemes, forms, senses, entity schemas) leaves the call as it is written with the problem `NoValueType`, which names it.
- **Dates** are written without their calendar, as there: a Julian date looks as a Gregorian one. A year of our era of one or two digits is told by the message
  `wikibase-time-precision-CE`, whose Ukrainian text in Wikibase 1.47 says "до н. е." (before our era). That is a mistake of the translation, and it is copied.
- **Numbers** are in the wiki's language, unless they would lose digits by it: then they are as the item has them, as there.
- **Margins** of quantities are exact, as PHP with `bcmath` has them, which Wikimedia's wikis run.
<<<<<<< HEAD
- **Places on Earth** are a `<maplink>` in the form with links where `WikidataSettings.hasMaps` says so, as on Wikimedia's wikis. The renderer does not know that tag
  and tells `NoTag`. Without maps they are written as in plain text.
- **Formulas and musical notes** are `<math>` and `<score>` in the form with links, their text not escaped, as in the extensions Math and Score.
- **Addresses of identifiers** come from the property's `P1630`, maps and tables from Commons, as on Wikimedia's wikis.
=======
>>>>>>> origin/main
- **Units** are known by the addresses of Wikidata's items (`http://www.wikidata.org/entity/`), and the item `Q199` stands for none. Another address is shown as
  it is.
- **Snaks that a module makes itself**, which no item has: a value without `value`, a unit that is a property or an empty text, a time with an hour and no day,
  and an address with a value of another type may be shown where Wikibase refuses them, or the other way round.
<<<<<<< HEAD
- **`{{#property:}}` and `{{#statements:}}` work on** when the modules of the page have done all that they may, as there. They have as much work of their own.
=======
- **`{{#property:}}` works on** when the modules of the page have done all that they may, as there. It has as much work of its own.
>>>>>>> origin/main
- **`{{WBREPONAME}}`** is the wiki's message `wikibase-repo-name`, which is one of `Wikidata.MessageKeys`, else `WikidataSettings.repositoryName`.
- **Languages:** the texts are in the wiki's language, also on a page that is in another one.
- **The category of pages with an unknown property** (`unresolved-property-category`) is not told, as no other category that MediaWiki keeps for its own
  checks.
