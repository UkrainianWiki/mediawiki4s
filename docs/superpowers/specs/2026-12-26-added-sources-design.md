# The sources that a campaign's edits added (design, 26 December 2026)

**Status:** the outline (how it is switched on, what a source is, what the report shows, who counts, how
the texts are read, a check by hand before it is relied on) was approved by the owner on 26 December
2026. The rest is the author's, open to correction at review.

## Intent

A campaign such as [#1Lib1Ref](https://meta.wikimedia.org/wiki/The_Wikipedia_Library/1Lib1Ref) asks each
participant for one source. The metrics bot counted its tagged edits and called everyone who made one an
editor. An organiser wants to know how many sources were added, and how many of the edits did what the campaign asked.

Goals: two figures that can be explained to a reader, nobody dropped from the people silently, and an
error rate known before the figures are used. Not a goal: whether a source is a good one, or supports
the sentence before it.

## Approaches

| | For | Against |
|---|---|---|
| **The texts before and after each edit, read for their sources** (chosen) | tells a new source from one cited again, and a source from a link; the same whoever made the edit and with whatever editor | two texts to read for each edit |
| The size of the edit, or its tags | nothing more to read | says nothing of sources |
| The external links that an edit added (`prop=extlinks`, the links tables) | the wiki counts them | books and articles without an address are missed, and links that are no sources are counted; the tables have no history |
| The parsed page (`action=parse`), counting its footnotes | templates are expanded | one request for each text; entries of a list of literature have no mark in it |

## What a source is

Read from the wikitext by `Citations`:

- a footnote with a text of its own, each text once. One of a group (`group=`) is a comment. One that holds only
  a short citation (`{{sfn}}`, `{{harvnb}}`) cites what is described elsewhere. An empty one, one in a
  comment and one moved into `<references>` are nothing new (one moved into the parameter `refs` of a
  template still reads as cited again);
- an entry of a section of literature or sources, by the headings that the wiki's language uses for
  them (those of the English, Simple English and Ukrainian Wikipedias; on any other wiki only footnotes
  are read, and the notes name it);
- an entry of a section of external links that describes a printed work: a template for a book or an
  article, an ISBN, or pages. People often list a book there. Any other entry is a link.

An edit **added a source** when the article has more sources after it than before, or more footnotes and
short citations: citing once more what the article had is what such a campaign asks for too. **Sources
added** counts only the first. The sources are compared by their number and not by their text, so a source
that was completed or corrected is not a new one, and one that took another's place adds nothing.
For the same reason an entry that was marked up anew or moved between sections may be told as added.

## What is counted

`counts` `sources` in a `hashtag` row turns it on; Commons, which has no articles, is refused. The edits
are the tagged ones by people, neither reverted nor restoring an earlier text. One outside the main
namespace added no source.

- `edits_with_sources` and `sources_added` belong to the activity and are never added up over the year, as `edits`.
- An article begun with a tagged edit is in neither, since all of its sources are new: the notes have the
  number of such articles and of their sources.
- The notes also tell the edits that only cite a source again, those that only added a link, those not
  checked since a text is hidden or deleted, and the wikis where only footnotes are found.

## Who counts

The rule `tagged` has two values. By `tag`, built in, whoever made a tagged edit is an editor, as before. By
`source` only whoever added a source, or began an article with one, is. An edit that could not be checked
counts by both: nobody is dropped without a reason. The built-in setting already compares the two, so
`local/differences.tsv` lists whom the stricter rule would leave out, and a decision settles one account.
The rule is told in the reports only where a row asks for sources. Which articles were improved does not follow it.

## Reading the texts

Each tagged edit now has its revision's id, from the history files, the replicas and the API alike.
`WikiReads.sourceChanges` asks the wiki for 50 revisions at a time, then for those before them, and
compares each pair. Neither the history files nor the replicas have texts, so this read is always the
API's. The cache keeps two things: the change, one file for each edit, and the wiki's own answers with
the texts, about 1 MB for a hundred edits. A change in what `Citations` takes for a source gets a new
number in `CachedReads.Versions`, and is then read from those answers without asking the wiki anew,
within the day or with `--keep`. Two tagged edits of one
page by one account in the same second, which used to count as one, are now two.

## Measured

On two rounds of a campaign on the Ukrainian Wikipedia in 2026 (nearly a thousand tagged edits of articles
that stood, the history files of 2026-11, texts read on 26 December 2026):

- about nine edits of ten added a source; the others changed one that was there, added a link, or did something else;
- **taken for a source:** 50 edits chosen at random were read by hand, and none was wrong;
- **taken for none:** all 99 were read, and 3 had added a source: one under a heading that is not a
  list of sources, one under a heading of publications, one after markup that is never closed. In 3
  more one source took another's place, which is no addition by the definition above.
- The finished bot gave the same figures as the measurement, but for the days, which it takes in the
  affiliate's time zone, and a temporary account, which it leaves out. Its first run took 3 minutes 18 seconds
  for both rounds, the files of a year among them.
- The stricter rule would leave out one person of the two rounds.

A review then made the reader stricter on comments and empty footnotes. Read again, one verdict of 982
changed, that of an edit which had put in an empty `<ref />`, and the number of sources stayed the same.

No heading was added for the edits missed: it would take in lists of a person's own works, which are
no sources.
