# Decisions and known gaps of `mediawiki4s-dumps-categories`

A new decision or gap goes here.

## Decisions

- A category is a `CategoryName` and an article a `PageTitle` ([the design](../../docs/superpowers/specs/2026-12-31-category-graph-titles-design.md)). The graph's file has the titles with underscores all the same, as the tables do: files kept before stay readable, and the bytes are changed where they become a `String` anyway.

## Known gaps

- `categorylinks.cl_to`, the parent's title in older runs, has no typed column: today's schema lacks it, so it is read with `raw`.
- An older spelling in the names of the Ukrainian Wikipedia (`проекту` for `проєкту`) is not read as a rating: one page was in such a category on 2026-12-01.
