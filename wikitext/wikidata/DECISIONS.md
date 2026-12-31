# Decisions and known gaps of `mediawiki4s-wikitext-wikidata`

What the module does where MediaWiki leaves a choice, where it does otherwise than MediaWiki 1.47 with Wikibase, and what it does not have. A new
decision or gap goes here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../CONTRIBUTING.md#the-wikitext-parser).

## Ids

- An id is one that Wikibase takes: `Q42` or `q42`, and neither with blanks around it, zeros before the number nor a number over 2147483647.
- **Lexemes and media files** (`L7`, `M5`) have no id here. Whether a wiki takes them goes by its extensions.

## The source of the entities

- A source that does not know about an entity leaves it out, and the call stays as it is written with the problem `ItemNotKnown`. It never looks as if there were
  none.
- A source may have the names of entities and their pages apart from the whole ones (`EntitySource.summaries`): a page reads the names of far more than it reads
  whole. The first question about an entity asks for all that the wiki itself may need: the names in the languages in which it looks for them, and the page here. An entity that is read
  whole is asked for only whole. Without summaries all of it is read from the whole entity, once a page. This counts as work of the modules, a step a letter,
  where MediaWiki has tables for both: a page may take the names of about a thousand million letters of entities.
- The source over Wikidata's API is `LiveEntities` of `mediawiki4s-wikitext-api` ([its decisions](../api/DECISIONS.md#the-items-of-wikidata-liveentities)). The badges of an item ask for it whole there.
- A text that is no entity is as an entity that the source does not know about, and `entityExists` alone does not look into it.
- A text given to `EntityTexts.of` that is no entity is refused at once, and not taken for a missing one.

## What modules get

- **A page may read so many entities whole** as `WikidataSettings.entitiesOfPage` says, 500 on Wikimedia's wikis and 400 on Commons. One more ends the module, and no `pcall`
  catches it. Labels, pages of an item, their badges, looking for a referenced entity and whether there is an item do not count, as in Wikibase. `{{#property:}}` or
  `{{#statements:}}` of one more shows Wikibase's error in its place.
- **A merged item** is read where it was merged into, one step only: of an item merged into a merged one there is nothing. The page uses both.
- **Languages written in several ways** (Chinese, Serbian, Crimean Tatar and 12 more): a wiki in the language itself takes a label in any of them as it is, in MediaWiki's order
  (`TermLanguages`). Where MediaWiki changes the letters, for one way that is asked for (`zh-hans` from `zh-hant`) and for `sh` and `tly`, the call stays as it is
  written with the problem `NoLanguage`.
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
- **Dates and numbers are written in every language that MediaWiki knows.** Wikibase takes of a language's format of a date the letters for the day and the month alone, so
  a day is `8 1 2001` in Japanese, and writes the year with the digits 0 to 9 where the day has the language's own. It is compared with the answers of wikis in seven
  languages, 63 pages each (`WikidataLanguagesSpec`), with no difference.
- **Numbers** are in the wiki's language, unless they would lose digits by it: then they are as the item has them, as there.
- **Margins** of quantities are exact, as PHP with `bcmath` has them, which Wikimedia's wikis run.
- **Places on Earth** are a `<maplink>` in the form with links where `WikidataSettings.hasMaps` says so, as on Wikimedia's wikis. The renderer shows it
  where it has `MapRules`, and else tells `NoTag`. Without maps they are written as in plain text.
- **Formulas and musical notes** are `<math>` and `<score>` in the form with links, their text not escaped, as in the extensions Math and Score.
- **Addresses of identifiers** come from the property's `P1630`, maps and tables from Commons, as on Wikimedia's wikis.
- **Units** are known by the addresses of Wikidata's items (`http://www.wikidata.org/entity/`), and the item `Q199` stands for none. Another address is shown as
  it is.
- **Snaks that a module makes itself**, which no item has: a value without `value`, a unit that is a property or an empty text, a time with an hour and no day,
  and an address with a value of another type may be shown where Wikibase refuses them, or the other way round.
- **`{{#property:}}` and `{{#statements:}}` work on** when the modules of the page have done all that they may, as there. They have as much work of their own.
- **`{{WBREPONAME}}`** is the wiki's message `wikibase-repo-name`, which is one of `Wikidata.MessageKeys`, else `WikidataSettings.repositoryName`.
- **Languages:** the texts are in the wiki's language, also on a page that is in another one.
- **The category of pages with an unknown property** (`unresolved-property-category`) is not told, as no other category that MediaWiki keeps for its own
  checks.

## Signs of formulas

For `<math qid="Q…">` `SignsOfItems` tells what the signs of the formula stand for, as the extension Math does (`MathWikibaseConnector`).

- **The properties are Wikidata's**, by the numbers that the extension has and [no wiki of Wikimedia changes](https://noc.wikimedia.org/conf/InitialiseSettings.php.txt): the parts of the item (`P527`), or without any what its formula has (`P7235`); a sign is `P416`, `P2534` or `P7235`, what it stands for `P527` or `P9758`, in the statement or its qualifiers.
- **Ranks do not count**, deprecated ones neither. Of a sign that is there twice the last one counts, also when it has no page.
- **Only things whose signs the formula has are asked for**, with their pages and names. An item or a thing that was merged into another has no links, as there.
- **The entities are not counted** among those that a page may read (`entitiesOfPage`), and `Used.entities` does not have them: the wiki does neither, so it does not make a page anew when such an item changes. The formulas of a page may ask for 5,000 entities, where the wiki has no limit; those after them have no links, with the problem `OverLimit(formula-items)`. An entity counts before it is asked for, also when nobody knows about it.
- **What the formulas ask for is bounded in two more ways.** The JSON of an item is read with the work that parser functions have; when that is used up, no formula asks for anything more (`OverLimit(luaWork)`). And with 100 million characters of JSON held for the page they stop too, since a source without names apart gives each thing whole.
- **The things of one formula are asked for in one question** where the source has names apart (`summaries`); whole ones are asked for one at a time, so that not all of them are in memory before they are counted.
