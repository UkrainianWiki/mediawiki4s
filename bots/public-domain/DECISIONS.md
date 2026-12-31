# Decisions and known gaps of the public domain lists bot

A new decision or gap goes here.

## Decisions

- **The bot's contact is not decided.** `BotConfig.forSite` refuses a Wikimedia host without an operator contact, and the privacy rules ([CLAUDE.md](../../CLAUDE.md#privacy-rules)) name the bots that may use the project's page as the default; this one is not among them. Until the owner decides, it runs only with `MEDIAWIKI4S_USER_AGENT` set.
- **No red link is made of a label.** An author without a uk.wikipedia article is written as their label, in plain text, with a link to their item. A red link waits for a check in `prepare` that the title is free, a later step: a public list must never point to a namesake, a disambiguation page or a redirect.

## Open questions

- **Article 31(6) and a term that had already ended.** The law's text does not say whether a posthumous rehabilitation may lengthen a term that had ended before it. It does not arise for rehabilitations before the term ended, which is every case of a list year. The code does not decide it.

## Known gaps

- **Wikidata's own candidates are not read:** those who died in the year and have no article in the uk.wikipedia category, or no article at all but a tie to Ukraine. It is the design's first later step.
- **An author template called through a redirect is not read.** The year is read from the calls of `{{автор}}` by that name; a search hit without such a call that gives a year is `unconfirmed`, for a person to read.
- **The hint of uk.wikipedia reads only words that start with «реабілітов».** «Посмертна реабілітація — 1956» or «реабілітували 1956 року» give no hint; the person is listed as posthumously rehabilitated all the same.
- **A lead on Commons is found by a name as written.** A request's text is read, not its title, and a name counts only as whole words in the order of the label or alias: an inflected form (the genitive of a Ukrainian name), another order, another transliteration or a surname alone names nobody. Subcategories are read one level down, and a request that is a redirect is not followed. An undelete request is listed all the same; a request of the freedom of panorama category is then missed.
- **wikisource.tsv's title for an author without a page is a suggestion.** `Автор:{uk label}` is not checked, so it may be a namesake's page; `linked` says only whether the item or a page of uk.wikisource names the author's page.
