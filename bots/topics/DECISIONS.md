# Decisions and known gaps of the topics tool

A new decision or gap goes here.

## Decisions

- The error of a second `share` of a pair names the two categories in the order of their names, whichever way the lines have them.
- Every project's rating of an article is kept and listed, and the columns `quality` and `importance` are only the tool's choice among them: in the Ukrainian Wikipedia's run of 2026-12-01 projects that rated the same article disagreed on its importance in 39% of the cases, on its quality in 7% ([the design](../../docs/superpowers/specs/2026-12-31-article-ratings-design.md)).
- **A topic's own project is found by its name, not by its articles.** Of 26 topics tried on the Ukrainian Wikipedia's run of 2026-12-01, 17 have a project of their name. The best score by shared articles (`LikelyProject.score`) found 12 of these: a project that has rated little of its subject (theatre: 1% of the list) falls behind a neighbour. So the score only makes a proposal for a person, above 0.2; the 9 topics without a project had at most 0.20. Most topics were chosen by the names of projects, and the limit was set on the same topics, so both figures flatter.
- **A project of another wiki is matched by Wikidata's items and written to a file of its own** ([the design](../../docs/superpowers/specs/2026-12-31-ratings-of-another-wiki-design.md)). Its importance is for that wiki's readers, so it never fills an empty cell of ours. A person names the project in the topic's file: nothing guesses it.
- **When a replica does not give a project, the API is asked,** unlike in the metrics bot, which stops, since its figures have to say where they came from. Here both sources give the same articles, and the file says which it was. A rating of which the wiki has noted only one word is given by the replicas alone: the API then leaves out both.
- **Statements from a dump are the same kind of file as those of the service** (`StatementAnswers`), so that a command need not know which it works on. The file names its source, the newest day wins, and what the other source had for a day is put aside and never written over, if it can be read: the service's of a past day cannot be had again. It is given its second name before the new file takes its place, so a stop between the two leaves the day a file. Statements of a cut dump say so in the file and are always made again. The two were [compared](../../docs/research/2026-12-31-topics-from-a-dump.md): what differed was edited between the two days, or is a scholarly article, which the service leaves out.
- **P361 (part of) is fetched once, of every item**, since the judges follow it from part to whole. A rule that names it reads the same set, so it sees more than the wiki's pages.
- **A dump of Wikidata is asked the judges' sets too, as the service is**, so that the statements of an older day can judge a rulebook.
- **A topic with no judged certain article before an entry counts as 0% clearly wrong** (`Comparison.wrongCertain`, `Comparison.spoiled`), so an entry that brings its first judged articles may be left out for the wrong ones among them. This errs on the careful side. Of `right` such a topic is left out, for there 0 would count as a gain.
- **A number at a limit is at it, though a `Double` has it a little beside** (`measure.Limit`, `Climb.isReached`). Shares of two counts are compared as counts (`Part`) or need nothing; differences and means have a tolerance of a billionth, and the climb, whose rounds end a little under the solved chance in a loop, one of a hundred-millionth at the cut of a tenth. Of the four references of ukwiki's vote of 2026-12-01 some 67 chances were a rounding under the cut, and four were truly under it by two to ten millionths, so the tolerance must not be wider.
- **The vote counts references only, not their categories,** so a topic may have any number of references (`Vote`). No command told how many categories of a reference hold an article.
- **An entry on few judged articles is told, not refused** (`Tested.weighed`, `Judged.Enough`): `test`, its table and the log say that under a tenth of what comes or goes is judged, for the certain lists and for those with the undecided, and a person decides.
- **A rule that takes the place of one is tried against the rulebook without either,** so its numbers are its own and not the difference of the two texts, which `diff` tells.
- **The log's line is written after the entry,** so a program killed between the two leaves a change without its line, never a line for a change that is not there. The same `accept` again writes the line, but not what the entry replaced; a rule that `reject` had moved is given by its file in `rejected/` (README, "A killed command").
- **A rule's file that is a link is not written** by `accept` or `reject`, since it may lead to another rule; a linked `marks.tsv` is, and stays a link.

- **`reject` refuses a rule or a lock that an `except` line names before it writes anything** (`Rulebook.excepting`), and does not leave it to the rulebook read back: a kill in between would leave one that cannot be read.
- **After a change the rulebook is read again and compared with the one expected** (`Rulebook.says`), so that a change of more than the entry is taken back, such as a rule's text that another rule's file is a link to.

## Known gaps

- `reject` of a rule to which the file of another rule is a link is refused only when the rulebook is read back. Killed in the middle, it leaves a rulebook that cannot be read, until the file is moved back from `rejected/` under its old name.
- `missing` of `list --beside` rests on the items: an article here without its item, or with a wrong one, is counted as missing, and so is one written after the run.
- `prepare` has not been run against Wikimedia's own replicas, so nobody knows yet how long they take beside the API.

Those of the tool are in its [README](README.md#known-gaps).
