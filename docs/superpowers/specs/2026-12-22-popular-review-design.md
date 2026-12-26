# The popular bot's review table

Date: 2026-12-22. Status: approved by the owner (option 1, "edit the list"; option B, "a fresh count
with the table's decisions"). Follows the cards (`2026-12-22-popular-cards-design.md`).

## Intent

Which articles a published list leaves out, and how a card names an article, are editorial
decisions. They belong to the person who runs the bot, made while looking at the numbers, and kept
as a record from one year to the next. Today they are partly fixed in the code (a list of excluded
titles for `uk.wikipedia` in the bot's resources, the 5% and 95% mobile cut-offs, the ten rows of a
card) and partly typed into two side files (`--exclude`, `--names`). The 2026 run showed the cost:
each leave-out was argued in a conversation and applied by hand.

## Goals

- One file, the review table, holds every editorial decision of a list: a reason to leave an article
  out, and the name a card gives it. A person edits it in a spreadsheet (Google Sheets).
- The bot writes the table, pre-filled with what it knows; it reads the table back and applies it to
  a fresh count. The numbers on a list or a card always come from the count, never from the table.
- Every count that shapes the output is a parameter with a default: the articles of the list, the
  spare rows of the table, the rows of a card, the mobile cut-offs of the flag.
- A decision carries over: this year's table can start next year's.

## Non-goals

- The bot does not decide what to leave out. The flag ("perhaps not readers") stays a hint.
  (Amended 2026-12-26: on the page of `popular ui` a flagged article is left out until a person
  unticks it; the command line still only flags.)
- No editing of numbers: a changed number in the table is rewritten by the next run.
- No settings file of rules applied blind (the owner's option 2).
- The cards' layouts do not change, beyond dividing their bar area by a parameter.

## Approaches

1. **Edit the list, draw from it (A).** `--cards-from table.tsv` draws the cards from the edited
   file without counting. Fast and independent of the cache, but an edited number reaches a card,
   and the wiki and period must travel in the file.
2. **A fresh count with the table's decisions (B), chosen.** The run counts as now (about 30 s from
   the cache) and applies the table's leave-outs and names by page id, else by title. The figures
   stay the bot's; the table replaces `--exclude` and `--names`.
3. **A settings file of rules (rejected by the owner).** Decisions made before seeing the list.

## The table

A TSV file with a header row; columns are found by their header, so a person may reorder them or add
their own, which the bot keeps in no way (it rewrites only its columns, see below).

| column | written by | meaning |
|---|---|---|
| `place` | bot | the article's place in the count, before any leave-out |
| `page_id` | bot | the article's page id, to follow a rename |
| `title` | bot | the article's title now |
| `readers` | bot | readers' views in the period |
| `all_traffic` | bot | all traffic, only when `--all-traffic` |
| `mobile` | bot | the mobile share, a whole percent |
| `flag` | bot | `perhaps not readers` when the share is outside the cut-offs, else empty |
| `suggested_name` | bot | the name a card would use: the Wikidata label, else the title, the patronymic rule applied |
| `card_name` | person | the name a card uses instead; empty means the suggestion |
| `leave_out` | person | a reason to leave the article out, or `yes` without one; `no` keeps it; empty keeps it, but see the amendment above |

- **Rows:** the first `--top` + `--spare` articles of the count, excluded or not, in the count's
  order; then every row of the review read in whose article is not among them, with `place` empty,
  so that its decision is kept for a later period.
- **Matching** a row of the review read in to an article: by `page_id` when the row has one, else by
  `title` (underscores read as spaces). A row that matches nothing in the count is one of the kept
  rows above, and the run says how many there are.
- **Reading:** blank lines and lines that start with `#` are skipped; a missing `title` column, or a
  header without both `title` and `leave_out`, is a usage error naming the file. Cells are trimmed.

## The run

```
popular --wiki uk.wikipedia --year 2026 --top 50 --spare 50 --review-out review-2026.tsv
# edit review-2026.tsv in a spreadsheet, download it as TSV
popular --wiki uk.wikipedia --year 2026 --top 50 --spare 50 \
        --review review-2026.tsv --review-out review-2026.tsv \
        --out list-2026.txt --cards cards-2026/ --card-rows 10
```

1. Count and rank the first `--top` + `--spare` articles with no exclusions (the ranker's deleted
   pages stay notes, as now).
2. Apply the review: the published list is the first `--top` of them whose `leave_out` is empty. When
   fewer remain, the run stops before writing anything: `list short by {n}: raise --spare`.
3. Write the list (`--out` or the standard output) as now, numbered 1 to `--top` after the
   leave-outs; write the table to `--review-out` (which may be the review's own file); write the
   cards from the list's first `--card-rows` articles, each named by its `card_name`, else its
   `suggested_name`.
4. Notes: each left-out article with its views and reason, each `card_name` used, the number of kept
   rows that are not in this count, and `list: {n} of {top} articles ({k} left out, {s} spare
   unused)`.

`--min-views` keeps its meaning: the table holds every article with at least so many views, and
`--spare` with `--min-views` is a usage error.

## Parameters

| option | default | replaces |
|---|---|---|
| `--top N` | 50 | (as now) |
| `--spare N` | 50 | new; at least 0 |
| `--review FILE` | none | `--exclude`, `--names` |
| `--review-out FILE` | none | new |
| `--card-rows N` | 10 | `CardSvg.CardRows` |
| `--flag-mobile-below P` | 5 | `Ranked.FewMobile` |
| `--flag-mobile-above P` | 95 | `Ranked.MostMobile` |

- `--card-rows` is checked against a range measured on the four cards (the builder's: render each
  count and keep those whose rows, numbers and two-line names still fit their pitch on both shapes);
  `--card-rows` above `--top` is a usage error.
- `--flag-mobile-below` and `--flag-mobile-above` are whole percents, 0 to 100, below less than
  above.
- `--card-rows` needs `--cards`, as `--bar-width` does.

## What is removed

- `--exclude`, `--names` and `--no-default-exclusions`: the table holds what they held.
- The resource `exclusions/uk.wikipedia.tsv` and `Run.wikiExclusions`: nothing about a wiki's
  editorial choices stays in the code. The README gives its six titles and reasons (those of the 2025
  list, with the post's address) as the lines to start a first table with.

## Calls made by the author, for the owner to check

- Two name columns (`suggested_name`, `card_name`) rather than one, so that a later Wikidata label
  still reaches a name nobody corrected, and a correction is never overwritten.
- Rows of the review that the count lacks are kept at the end of the table, not dropped, so that
  "Радіо Свобода: technical" survives a year it is not read.
- Matching by page id first, so a renamed article keeps its decision.
- The six built-in titles leave the code for the README rather than for a file in the repository,
  since a file there would again be a choice made in the code.

## Left to the builder

- The measured range of `--card-rows` and how `CardSvg` derives a row's sizes from the pitch.
- The order of the notes and the exact wording of the usage errors, within the meaning above.
- Whether the table's reader and writer live beside `Render` or in a package of their own.
