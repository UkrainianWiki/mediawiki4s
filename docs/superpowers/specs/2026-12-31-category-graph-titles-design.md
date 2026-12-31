# Typed titles in the category graph: a short design

## Why

What the library answers and takes is a title type everywhere but in `CategoryGraph` and the topics tool, which hold `String`s with underscores. [The titles design](2026-12-24-titles-design.md) left them out only because another branch was changing the tool then; that branch has landed. Today a category's name, an article's title and a line for a person are all `String`, and each place must know whether the underscores are still there: the tool calls `Titles.spaced` in 37 places.

## Goals

- `CategoryGraph` takes and gives a category as a `CategoryName` and an article as a `PageTitle`.
- The topics tool holds them so in its rulebook, its lists and its texts, and `Titles.spaced` is gone.
- What the tool writes stays the same to the byte, and kept graphs stay readable.

Not goals: reading `cl_to` typed (a gap of its own); the other ports that [model's guide](../../../model/CLAUDE.md) names (the metrics and the popular bot); any change of a rulebook's files.

## Approaches

**The types.**

1. *`CategoryName` and `PageTitle`* (proposed). `graph.name(node)` instead of `title(node)`, since the word is a name in the title types. An article is in the main namespace, so its title has no prefix and is a whole `PageTitle`.
2. `CategoryTitle` for a category, as the titles design had it: a prefix would be put before each name and cut off again, for the tool writes names without it.
3. `TitleText` for an article, as the graph's list of gaps has it: every caller would write `.inMain`.

**The graph's file.**

1. *It stays as it is, with underscores* (proposed, and the owner's rule for stored forms in the titles design). The bytes are changed on the way in and out, where they become a `String` anyway. The version stays 1.
2. Spaces in the file, version 2: every kept graph becomes unreadable and is made again from the run, which the site may no longer have. Nothing is won by it.

## Decided

- In memory a graph holds the text with spaces, and `CategoryName` and `PageTitle` are made by their constructors when handed out: no cast.
- `Builder.category`, `article` and `member` take the types, so a caller cannot give the two forms side by side.
- A label in a rule that has an underscore still names no category, as in SPARQL's answers; the type alone would let it through.
- The library is not released yet, so nothing old is kept beside the new. One pull request.

## What changes for a person

Nothing in the lists. One message of a rulebook's reader, that of a second `share` of a pair, names the pair sorted, now by the names with spaces, so its two names may stand the other way round.
