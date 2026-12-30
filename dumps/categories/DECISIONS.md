# Decisions and known gaps of `mediawiki4s-dumps-categories`

A new decision or gap goes here.

## Known gaps

- The titles of a `CategoryGraph` are `String`s with underscores, as the tables keep them, and not `CategoryName` and `TitleText`. The graph's file and what the topics tool makes of its rulebooks have that form too, so all three change together.
- `categorylinks.cl_to`, the parent's title in older runs, has no typed column: today's schema lacks it, so it is read with `raw`.
