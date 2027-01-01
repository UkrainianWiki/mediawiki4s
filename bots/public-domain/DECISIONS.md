# Decisions and known gaps of the public domain lists bot

A new decision or gap goes here.

## Decisions

- **The bot's contact is not decided.** `BotConfig.forSite` refuses a Wikimedia host without an operator contact, and the privacy rules ([CLAUDE.md](../../CLAUDE.md#privacy-rules)) name the bots that may use the project's page as the default; this one is not among them. Until the owner decides, it runs only with `MEDIAWIKI4S_USER_AGENT` set.
- **No red link is made of a label.** An author without a uk.wikipedia article is written as their label, in plain text, with a link to their item. A red link waits for a check in `prepare` that the title is free, a later step: a public list must never point to a namesake, a disambiguation page or a redirect.

- **uk.wikisource's field is read for every candidate, whatever year it gives** (2026-12-31). After Wikidata, `prepare` reads the author page of each candidate who has one (the item's sitelink, else the page that named them) and adds the first year of each `реабілітація` field as a source, so that one who died in Y − 71 and was rehabilitated after death later is not listed by the death. A field that writes no year holds a death in Y − 71 for review, as the category `Посмертно реабілітовані` does.
- **Wikidata's dump names candidates and is no source of a fact** (2027-01-01). The year of death that counts is that of the item as `prepare` reads it, so one whose date was taken away since is held for review, and one whose year was changed is under that year. Each such candidate says why they are one. A folder of a dump that was cut is refused: the people of its end would be missing without a word.
- **uk.wikipedia's hints are kept for every year the text gives.** A hint counts only when it comes after the death and may free the works in the list's year: in Y − 71, or in any year for one who died in Y − 71. The others would put thousands of rows of other years up for review. A hint that counts and disagrees with uk.wikisource's year holds the row (`RehabilitationsDisagree`, both years) until a `Rehabilitated` decision settles it.
- **A rehabilitation in the year of the death has no "in life" note.** The sources cannot tell whether it came before or after the death; both count from that year, so the year of the row is the same.

## Open questions

- **Article 31(6) and a term that had already ended.** The law's text does not say whether a posthumous rehabilitation may lengthen a term that had ended before it. It does not arise for rehabilitations before the term ended, which is every case of a list year. The code does not decide it.

## Known gaps

- **Wikidata's dead are read only with `--wikidata`,** from a dump some days old: one whose item was made or dated since is missed. A tie to Ukraine is what Wikidata says: a place of birth or death whose item has no country, or whose best country is another one, ties nobody.
- **No occupation is asked for.** Everyone who died in the year is a candidate, also those who were no authors (athletes, soldiers), from Wikidata as from uk.wikipedia's category; `exclude` leaves one out.
- **An author template called through a redirect is not read.** The year is read from the calls of `{{автор}}` by that name; a search hit without such a call that gives a year is `unconfirmed`, for a person to read.
- **The hint of uk.wikipedia reads only words that start with «реабілітов».** «Посмертна реабілітація — 1956» or «реабілітували 1956 року» give no hint; the person is listed as posthumously rehabilitated all the same.
- **A lead on Commons is found by a name as written.** A request's title and text are read, and a name counts only as whole words in the order of the label or alias: an inflected form (the genitive of a Ukrainian name), another order, another transliteration or a surname alone names nobody. Subcategories are read one level down, and a request that is a redirect is not followed. An undelete request is listed all the same; a request of the freedom of panorama category is then missed.
- **wikisource.tsv's title for an author without a page is a suggestion.** `Автор:{uk label}` is not checked, so it may be a namesake's page; `linked` says only whether the item or a page of uk.wikisource names the author's page.
- **A rehabilitation that no source records is not known.** One who died in Y − 71 and was rehabilitated after death later, whom neither uk.wikisource's field nor uk.wikipedia's category or text marks, is listed by the death: a limit of the data, which the press sheet's check note tells.
- **The US note on Commons is cautious, not exact.** It says that every work published from Y − 95 on is protected in the US; it does not tell the works first published in 1978 or later (life + 70 there) or those that were already free in Ukraine in 1996, which URAA did not restore.
- **A born year is the first of the best P569 years.** Where Wikidata gives several, the list shows one of them.
- **A redirected occupation or work keeps its old id,** so a note by occupation is missed where Wikidata merged the occupation's item.
- **`missing` names an item without the reason** (no such id, or statements that cannot be read).
- **Names on Commons:** a stress mark (U+0301) in a label defeats a match, and only English aliases are read.
- **Commons' leads are given for every candidate,** also those of other years and for review; the status column says which.
- **The ЕСУ link's form is not checked** against the formatter URL of P4613, nor ВУЕ's against P9765's; it is in the review table only.
- **Tests not written:** a search continued over two answers, a missing page among the texts of a category, Wikidata's second batch and `novalue`, the messages of the extra rules of the decisions file, and the year of the views in `PrepareSpec` (`FactsSpec` pins it).
- **The command line's hints:** "run prepare" leaves out `--decisions`, the jar's path is not quoted, a failure of the page-views API prints only its class, and the fallback to the home cache folder is not tested. Its front-end helpers are copies of the topics tool's, to be moved to `botsCommon`.
- **Wording:** uk.json's `commons-building` text is to be read again by a Ukrainian speaker; `Prepared.load` has a case for `IOException` that `NonFatal` would catch too.
