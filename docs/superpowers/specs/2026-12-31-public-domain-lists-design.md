# The public domain lists bot: design

**Status:** written 2026-12-31. The owner asked for the bot to be built at once (2026-12-31), for Wikimedia Ukraine's press release, which goes out after 3 January 2027.

## Why

On 1 January the works of authors who died 70 years earlier enter the public domain in Ukraine. Every year Wikimedia Ukraine publishes a press release about it, and articles in the press follow. The lists behind both are made by hand or, now, by language models. They go wrong in ways a program that reads data would not.

What happened in 2026–2027 shows how:

- **The AI-made list** (a shared document, 57 people) invented nothing about who died, but about 15 titles of works in 7 entries are invented or unsupported. They cluster where the uk.wikipedia article is a stub, and one was taken from the next entry. It also left out all 29 authors that uk.wikisource marks `реабілітація=1956`, while it explained the rule that frees them, and it listed people who are free in 2027 only in Russia or Spain without saying so. Its author says the count was limited on purpose.
- **A reader's comment on Suspilne's article** (28 December 2026) said the rule for posthumously rehabilitated authors had been dropped by the 2022 law. It was not: Article 31(6) of Law No. 2811-IX keeps it, and the national IP office's recommendations read it the same way. Suspilne rewrote its article to follow the comment, so the corrected text is now the wrong one.
- **ukwiki already has a page** for the list, `Вікіпедія:День публічного домену/2027 рік у публічному домені`, made for ListeriaBot from de.wikipedia's query. It has no rows, and the query knows no Ukrainian rule: it would list only who died in 1956.

The bot is for three readers, all served by one checked dataset:

1. **Wikimedia Ukraine's press release:** a data sheet of the most notable authors, each fact with its source, that a person writes the text from.
2. **The ukwiki list page:** the whole list under Ukrainian law, sorted, with the legal basis of each row.
3. **Volunteers who publish the works:** texts and scans for uk.wikisource and Commons; photographs, pictures of paintings and of sculptures, monuments and buildings for Commons, and files deleted from Commons for lack of freedom of panorama that may now be restored.

## Goals

- A year's list follows Article 31 of Law No. 2811-IX, and each row says which part freed it.
- Every fact comes from a source the row names: a Wikidata statement, a category, a template's field on uk.wikisource, or a person's decision with its link. A work is named only when Wikidata's P800 (notable work) names it. Nothing is written from a model's memory.
- What the data cannot settle is a review reason on the row, never a guess. A person decides it in a decisions file.
- The list is complete: no cap on its length. The press sheet takes the first rows of the same order.
- Rows are cross-checked where a person can see it: links to the Encyclopedia of Modern Ukraine (ЕСУ) and the Great Ukrainian Encyclopedia (ВУЕ) where Wikidata has them, and a link to Open List's search for rehabilitated authors.

## Non-goals (for this first version)

- **No writes to any wiki.** The bot writes files. Saving the ukwiki page (between markers, with `--confirm`, as the popular bot does) is a later step, once the page and the bot's contact are decided.
- No uploads or undeletion requests: the bot lists them for a person to file.
- No other country's list. The terms of the US matter for Commons and are told there (below); other countries' terms are not computed.
- No prose. The press sheet is facts in fixed sentences; the text of the release is a person's.

## Anti-goals

- A list that looks complete and silently drops the hard cases (the rehabilitated, films, co-authors). A hard case is listed with its review reason.
- A rule applied that the law does not have, or the reverse (the comment's mistake).
- Invented works, or works from a neighbouring entry.

## Approaches considered

1. **Fill the existing Listeria page** with a better SPARQL query. Cheap, and the page updates itself. But Wikidata has almost no rehabilitation data (P793 = Q705943 on 21 items in all), so the query cannot know who is freed by Article 31(6); Listeria has no review step and no way to name a source that is not on Wikidata. Rejected as the main tool. Wikidata statements the bot's reviewers confirm can be added later, and then any Listeria page gains from them.
2. **A one-off script** for 2027. Fast, but it is the yearly job again next year, and the lessons (sources, review reasons) live nowhere. Rejected.
3. **A bot on this library (chosen):** it reads Wikidata, uk.wikipedia, uk.wikisource and Commons through the bindings, applies the rules in tested code, keeps a person's decisions in a file, and writes the three outputs. It reuses the shared parts of `bots/` and grows into writing the page.

Wikimedia Polska's Memento-PD (on Toolforge, announced 2026-12-29) is the nearest tool elsewhere: lists built from Wikidata, by discipline, with flags for an article, an item and works on Commons. Its source and its handling of special rules were not found. uk.wikisource's `Модуль:Автор 2.0` shows a "до 70 р." badge from a hand-entered `реабілітація=`; ru.wikisource's `АП` template models the rehabilitation and the war-years rules. Both confirm that the rehabilitation year is entered by people, author by author.

## The law the rules follow

Law of Ukraine No. 2811-IX of 1 December 2022 "Про авторське право і суміжні права", in force since 1 January 2023 ([zakon.rada.gov.ua/laws/show/2811-20](https://zakon.rada.gov.ua/laws/show/2811-20); read from WIPO Lex's consolidated text of 15 April 2023, since the official site refused automated reading). Article 31:

- **Part 2:** 70 years counted from 1 January of the year after the author's death. A list of year Y has the authors who died in Y − 71.
- **Part 6:** for a posthumously rehabilitated author, 70 years counted from 1 January of the year after the rehabilitation. So a list of year Y also has the authors rehabilitated after death in Y − 71, and **leaves out an author who died in Y − 71 but was rehabilitated after death later** (free later). An author rehabilitated in life (Остап Вишня, 1955) is under part 2.
- **Part 4:** a co-authored work runs from the last co-author's death; an audiovisual work from the last of the five authors of Article 16(1) (director, script writer, composer, production designer, director of photography). The list is of authors, so this is a note on the row, not a change of its year: a film director's films are not freed with him.
- **Part 3:** anonymous and pseudonymous works run from publication, unless the pseudonym leaves no doubt. Not computed; a person's decision if it arises.
- There is no rule counting from publication within 30 years of death (that was the 1993 law) and none for authors of the aggressor state.
- Whether part 6 may lengthen a term that had already ended is not settled by the text. It does not arise for rehabilitations before the term ended, which is every case of a list year; it is written in the bot's DECISIONS.md as an open question, not decided in code.

**Commons also requires the US.** A work from Ukraine had its US term restored in 1996 (URAA), so a work published in Y − 95 or later (1932 for the list of 2027) is protected in the US for 95 years from publication, whoever its author. Buildings are free to photograph in the US; sculptures and paintings are not. The Commons output says this per kind of work and never marks a file as uploadable for the US.

Freedom of panorama: Article 22(10) allows pictures of works permanently in public places only where they "do not have independent economic value"; Commons reads that as non-commercial and keeps `NoFoP-Ukraine` ([Commons:Copyright rules by territory/Ukraine](https://commons.wikimedia.org/wiki/Commons:Copyright_rules_by_territory/Ukraine)). A monument or building becomes free to photograph when all its authors are free.

## How the bot works

The bot is `bots/public-domain`, split as the others: `botsPublicDomain` (`core/`, the engine) and `botsPublicDomainCli` (`cli/`, `Main` and the options); no page in this version. Package `bots.publicdomain`. Direct style on `Wiki[Identity]`, opened with `Sites.reader`, since it only reads.

Two commands:

- **`prepare --year Y [--decisions FILE]`** reads the sources and keeps what it read in `$XDG_CACHE_HOME/mediawiki4s/public-domain/{Y}/prepared.json` (else `~/.cache/…`), with the time it started inside; the next run of the year replaces it (changed while building, 2026-12-31). The file holds the people, and beside them what gives no row: the pages without an item, the uk.wikisource hits that their text does not confirm, the items that give no person, the Commons leads and the requests that could not be read. It is the only command that uses the network.
- **`list --year Y [--decisions FILE] [--top N] [--out DIR]`** applies the rules and a person's decisions to a prepared run and writes the outputs. It is offline and gives the same files for the same run and decisions.

### Candidates (prepare)

Each candidate keeps every source that named it, so differences between sources are shown and never merged away.

1. **uk.wikipedia, `Категорія:Померли {Y − 71}`:** its members (articles), joined to their items. A member whose item does not date its death to that year is a review reason. The category and Wikidata agreed to 1% in 2026 (637 and 644).
2. **Wikidata, died in Y − 71, later step:** humans with P570 in that year whose article is not in the category, and those without a uk.wikipedia article but with a tie to Ukraine (P19 or P20 in Ukraine, P27 Ukraine or the Ukrainian SSR, P1412 Ukrainian or Crimean Tatar; citizenship alone finds 9 of 765). This needs a query service client outside the topics tool, whose `StatementSource` reads only links between items; it is the first later step, and until then a known gap in DECISIONS.md.
3. **uk.wikisource, rehabilitated in Y − 71:** the pages of the `Автор` namespace (102) whose template `автор` has `реабілітація = Y − 71`, found by a phrase search (`insource:"реабілітація Y−71"`, 29 hits for 1956 on 2026-12-31) and confirmed by reading the template's field with `wikitext` `Fields`, so a match in other text is not taken; joined to their items by the page's `wikibase_item`.
4. **uk.wikipedia, posthumously rehabilitated:** the members of `Категорія:Посмертно реабілітовані`, each with the years its text gives beside a word of rehabilitation (a pattern over the article's text). This is a **hint**, never a source of the year: it opens a review reason that a person closes with a source, when it comes after the death and in Y − 71, or in any year for one who died in Y − 71 (changed while building, 2026-12-31).
5. **A person's decisions:** a row the file adds.

For each candidate `prepare` then reads its Wikidata item (labels and descriptions in uk and en, P569 and P570 with their precision, P106, P27, P19, P20, P800 with the works' labels and uk.wikipedia titles, P373 Commons category, P1472 Commons Creator page, the ids of ЕСУ and ВУЕ, the count of sitelinks, the uk.wikipedia and uk.wikisource titles) and the views of its uk.wikipedia article over the year Y − 1 from the page-views API (`dumps/pageviews`' `PageviewsApi`). Then it reads the uk.wikisource author page of every candidate who has one and takes the `реабілітація` field, whatever year it gives, so that one who died in Y − 71 and was rehabilitated after death later is not listed by the death (changed while building, 2026-12-31).

### Rules (list)

`Term` is a pure function of a candidate's facts and the decisions: the year it is free from and the part of Article 31 that frees it, or no year with the reason why. The list of year Y has the rows free from Y. Review reasons a row can have (each with what a person writes to close it):

| Reason | When |
|---|---|
| no death date / death date too vague | P570 missing, or coarser than a year |
| death dates disagree | several P570 years, or the item and the category disagree |
| rehabilitation year unsourced | only the ukwiki hint gives it |
| rehabilitation years disagree | the sources give different years |
| died in Y − 71, rehabilitated after death | the year depends on the rehabilitation; the row is left out once a person confirms a later year |
| films | an occupation of the five film roles: the note says films run from the last of their five authors |
| translations | translator: the note says a translation is its translator's own work |
| performer | singer, actor, dancer: a performer's rights are not an author's; a person decides if the row belongs |

A row with an open reason goes to the review table, not to the list. A decision closes it.

### The decisions file

A TSV the reviewers keep (in a wiki page or a shared folder; the bot reads a file), one line a decision: the item, the kind (`rehabilitated` with a year, `died` with a year, `include`, `exclude`, `note`), the value, and the source's link, which a `rehabilitated`, `died` or `include` line must have. A line with an unknown item or kind is an error with its line number; `list` reports every error before writing anything. Open List (ru.openlist.wiki, the most complete database of the victims of Soviet repression, which has rehabilitation dates) is blocked in Ukraine: the review table gives a link to its search for each rehabilitated candidate, and a year found there comes back as a decision with its link. Reading it by program, from where it can be reached, is a later step once its licence and terms are read.

### Order

By the views of the uk.wikipedia article in Y − 1, then by the count of sitelinks, then by name. The two numbers are columns, and the order is said above the table: no hidden weight.

### Outputs (in the folder of `--out`, `public-domain-{Y}` by default)

1. **`list.wiki`:** the table for the ukwiki page, between the markers `<!-- public-domain-bot:start -->` and `<!-- public-domain-bot:end -->`, made with `tables.WikiTable`: №; author (link to the article; without one, the label in plain text with a link to the item, never a red link, which could point to a namesake (changed while building, 2026-12-31)); years of life; occupations (up to three, uk labels); basis (`смерть {Y−71}` or `посмертна реабілітація {Y−71}`, with a note citing the part of Article 31); notable works (P800 only, else empty); uk.wikisource; Commons; sitelinks; views; notes.
2. **`review.tsv`** and **`review.wiki`:** every candidate, also those left out, with its status, its reasons, its sources and the links a reviewer checks it by (ЕСУ, ВУЕ, Open List's search, the item, the article).
3. **`press.md`:** the first N rows of the list (default 40) as a data sheet in Ukrainian: name, dates, occupations, the basis with the law's words, sourced works, links; the rows of the review table that a person should look at before writing; the paragraph on the law (parts 2 and 6, quoted).
4. **`commons.tsv`:**
   - every deletion request in `Category:Undelete in {Y}` (527 for 2027), with the candidates its text names;
   - the deletion requests in `Category:Ukrainian FOP cases/deleted` (6,630) whose text names a candidate who is a sculptor or an architect: undeletion leads, each to be checked, since a monument has other authors too;
   - each candidate who is a photographer, painter, graphic artist, sculptor or architect, with the Commons category and Creator page: what may now be uploaded, with the US note.
5. **`wikisource.tsv`:** each listed author whose occupation is writing or translating, with the uk.wikisource author page or a suggested title for it (changed while building, 2026-12-31), for volunteers choosing what to put on Wikisource.

Texts are Ukrainian, with English beside them, in `i18n/{uk,en,qqq}.json` through `Messages`.

## What goes in the library

- **A typed reader of Wikibase statement values** (a time with its precision and calendar, an item, a string, an external id) where `api/ext-wikibase` gives JSON only: it is the "next kind of value" the Wikidata facts design leaves open (`docs/superpowers/specs/2026-12-31-wikidata-facts-design.md`). It goes in its own pull request before the bot's, so the bot builds on a reviewed reader.
- Everything about copyright law stays in the bot: it is the bot's job, not MediaWiki's.

## Testing

- `Term` is tested on a table of real cases from 2027: Олександр Довженко (part 2, with the films note), Остап Вишня (rehabilitated in life: part 2), Микола Куліш (died 1937, rehabilitated 1956: part 6, free in 2027), an author who died in 1956 and was rehabilitated later (left out), a death date with only a decade, two sources disagreeing.
- `prepare`'s reading is tested against recorded answers with made-up items and names (the repository's rule), as the other bots' specs do; the template field reading against wikitext samples.
- The acceptance run is the 2027 list itself: the 29 rehabilitated authors of uk.wikisource are in the review table or the list, and every row of the list has a basis and only sourced works.

## Open, for the owner

- **The bot's contact:** `BotConfig.forSite` refuses a Wikimedia host without an operator contact, and the privacy rules name the bots that may use the project's page as the default. This one is not named yet. Until the owner decides, it runs only with `MEDIAWIKI4S_USER_AGENT` set.
- **Which page it will write,** once writing is added: the existing Listeria page, or a new one; and whether the decisions file lives on a wiki page.
- **Open List read by program:** its licence and terms first.

## Later steps

- The Wikidata candidates (source 2 above), read from the prepared Wikidata facts once they hold dates (`docs/superpowers/specs/2026-12-31-wikidata-facts-design.md`, "Open, for the owner"): who died in a year is then a lookup, not a pass over the dump (owner, 2026-12-31: no half-hour pass per run).
- Saving the list page with `--publish-list --confirm`, keeping the text around the markers.
- Confirmed rehabilitation years added to Wikidata as P793 = Q705943 with P585 and a reference, by a person, so that any Listeria list gains from them.
- Monuments: the authors of each monument of the Wiki Loves Monuments lists from its item (P170, P84), so the undeletion leads come from the lists and not from names in text.
- The page of the bot (`ui`), with the review table to tick, as the popular bot's.
