# Decisions and known gaps of the public domain lists bot

A new decision or gap goes here.

## Decisions

- **The bot's contact is not decided.** `BotConfig.forSite` refuses a Wikimedia host without an operator contact, and the privacy rules ([CLAUDE.md](../../CLAUDE.md#privacy-rules)) name the bots that may use the project's page as the default; this one is not among them. Until the owner decides, it runs only with `MEDIAWIKI4S_USER_AGENT` set.

## Open questions

- **Article 31(6) and a term that had already ended.** The law's text does not say whether a posthumous rehabilitation may lengthen a term that had ended before it. It does not arise for rehabilitations before the term ended, which is every case of a list year. The code does not decide it.

## Known gaps

- **Wikidata's own candidates are not read:** those who died in the year and have no article in the uk.wikipedia category, or no article at all but a tie to Ukraine. It is the design's first later step.
