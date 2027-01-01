# The Topics Tool's Measuring, Landed in Parts: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The third part of the topic rulebook, built on the branch `topic-metrics` and never merged, lands on `main` in four pull requests of code and one of the rulebook's data.

**Architecture:** The branch is brought up to `main` once, as a whole, so its own specs prove the result: the reference tree. Each pull request then takes a slice of that tree in the order of the packages, and after the last one of code `main` equals the reference but for the rulebook's data. The data waits for the owner's verdicts, which nothing else waits for.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, decline, scalatest; Python 3 for the script that moves files.

**Spec:** [2026-12-24-topic-lists-design.md](../specs/2026-12-24-topic-lists-design.md), in the branch's version, which adds the judges, the finders, links to discuss and the verdicts. It lands with Task 2. What each part does is in the branch's version of [2026-12-24-topic-rulebook.md](2026-12-24-topic-rulebook.md), Tasks 11b to 16c.

## Why not otherwise

- **One pull request of the whole branch:** about 19,800 lines, too much for one review, and the code would wait for the data.
- **Replaying the 53 commits on `main`:** the same conflicts many times over, and states in between that are of no use to anybody.

## Global Constraints

- No new behaviour: what the branch does and what `main` does are both kept. Where they meet (below), both hold.
- `main`'s lists do not change before Task 6: `bots/topics/rules/` stays as on `main` until then. With the same rulebook and data, `list`, `status` and `explain` write what they wrote before, but for lines that a pull request's text names.
- Packages: `AtOnce`, `ArticleCategories`, `Bits`, `StatementsCopy` and `Titles` go to `facts`; `KeptSelections` to `rule`, whose engine it runs; `measure` and `cycle` stay packages of their own. The order is `facts`, `rule`, `project`, `book`, `decide`, `list`, `prepare`, `measure`, `cycle`: each uses only those before it. `bots/topics/CLAUDE.md` is kept true to that.
- The privacy rules of the root `CLAUDE.md` hold; `scripts/check-private-strings.py` runs in the hook and is never bypassed.
- The tool writes to no wiki. `accept` and `reject` are run on the repository's rulebook only after the owner's verdicts.
- Each pull request is merged only when the owner approves that one. The next begins from `origin/main` after it.
- Measurements and logs: `${XDG_CACHE_HOME:-~/.cache}/mediawiki4s/perf/2027-01-01-topics-measuring/`, with a README.
- `P` is `ua/org/wikimedia/mediawiki4s/bots/topics`.

## Where the two sides meet

| On `main` since | On the branch | Both hold when |
|---|---|---|
| the statements' file is version 3, with its origin (`StatementOrigin`) | version 2, and a binary copy of it (`StatementsCopy`) | version 3 stays; the copy holds the origin too and its format is raised |
| P361 in rules (`Property.InRules`), fetched for pages and topics | P361 for judging, fetched whole; a rule may not name it | rules may name it; the set fetched whole serves both, and is fetched once |
| statements from a dump (`DumpStatements`) | sets for judging (`forJudging`) | a dump answers these sets too, which its interface allows as it is |
| ratings, and a project of another wiki (`list.Comparison`) | `measure.Comparison`, `rule`'s `Comparison` | each keeps its name in its package |
| typed titles (`CategoryName`, `PageTitle`) | titles as strings with `Titles` | the new code takes the types; `Titles` goes if nothing is left of it |
| the project's page as the default contact | a contact is required | as on `main` |
| `prepare` removes ratings of a graph made anew | `prepare` removes selections of files that are gone | both |

## Review Focus

- A folder kept by today's `main` (statements of version 2 and 3, a graph with its marks, ratings): every command reads it, and the copy is made beside the text without asking Wikidata again. Test in Task 1, step 4.
- Statements without the sets for judging, as `main` keeps them today: `list`, `status` and `explain` work; a command that judges says to run `prepare`. Test in Task 3.
- A wiki whose rulebook has no `concepts.tsv`, `foreign.tsv` or `log.tsv`, as `main`'s until Task 6: the finders answer, and say which judge is missing. Test in Task 4.
- A cut dump of Wikidata as the source of the judge's statements: the warning of `main` is still given. Test in Task 3.
- `accept` broken off half-way, or run twice at once: the rulebook is whole and the log has one line for each. The branch's `RulebookLockSpec` and `OutputsSpec`, in Task 5.

---

### Task 1: The reference tree

**Files:** the whole of `bots/topics` on a branch `topic-metrics-merged`, cut from `topic-metrics`; pushed as a backup, never a pull request.

**Interfaces:**
- Produces: the branch `topic-metrics-merged`, whose tree the next tasks take files from.

- [ ] **Step 1: Merge up to the move.** `git merge a732ce219`, `main` just before the packages moved (27 conflicts). Resolve by the table above. Documents: `main`'s form (a `CLAUDE.md`, `DECISIONS.md` and `README.md` in `bots/topics`), with the branch's content put where it belongs by the root `CLAUDE.md`.
- [ ] **Step 2: Test.** `sbt "all botsTopics/test botsTopicsCli/test"`. Expected: all pass. The number of tests is that of both sides but for specs that say the same; name each one left out.
- [ ] **Step 3: Move and merge the rest.** With `move.py` of `perf/2026-12-31-topics-packages/` and a map of the same places plus the six files above and their specs; commit; then `git merge origin/main`. Expected: conflicts in no file whose content both sides did not change. Compile and test as in step 2.
- [ ] **Step 4: What the table says is pinned.** Specs, each seen to fail first where the merge alone does not give it: a copy made of a version 3 file from a cut dump reads back `StatementOrigin.Dump(false)`; a copy of the branch's old format is made again; a version 2 text is read and copied; a rule with P361 is read, and P361 is fetched once; `DumpStatements.fetch` with `forJudging` gives what `StatementSource` gives on the same made-up items.
- [ ] **Step 5: The same lists.** On the kept data, with `main`'s jar and `main`'s rulebook, and then with the new jar and the same rulebook: `status`, `list` of Фізика, Музика and Біологія with `--undecided`, `explain` of one article of each. Expected: the same bytes, but for the lines that are named in the pull request of Task 2.
- [ ] **Step 6: The build's checks** (`scalafmtCheckAll scalafmtSbtCheck`, `scalafixAll --check`, `DocumentsSpec`), commit, push the branch.

---

### Task 2: What measuring stands on (pull request 1)

**Files:** all changes of the reference tree in `facts`, `rule`, `book`, `decide`, `list` and `prepare` and their specs; the design and the old plan in the branch's versions; of the command line only what these force (`prepare --graph-only`, `status`, `list --past-discussed`).

**Interfaces:**
- Consumes: the reference tree.
- Produces: `facts.AtOnce`, `facts.StatementsCopy`, `rule.Selections`, `rule.KeptSelections`, `book.Concept`, `Mark.read`, `Mark.Discuss`, `Decisions.discussed`, `Decisions.pastDiscussed`, `StatementSource.forJudging`, as they are in the reference tree.

- [ ] **Step 1:** On `topics-measuring`, take these files from the reference tree and cut the command line down to them.
- [ ] **Step 2:** `sbt "all botsTopics/test botsTopicsCli/test"` and the build's checks. Expected: pass.
- [ ] **Step 3:** Measure loading and `status` before and after at `-Xmx4g`, three runs each, and give the numbers in the pull request.
- [ ] **Step 4:** Repeat Task 1, step 5 with this jar. Expected: the same.
- [ ] **Step 5:** `bots/topics/CLAUDE.md`, `DECISIONS.md` and `README.md` say what is there now, and no more. Fresh review, pull request "Topics: a rulebook that knows concepts and links to discuss, read faster (1 of 5)".

---

### Task 3: The measures and the judges (pull request 2)

**Files:** `core/src/main/scala/P/measure/` (25 files) and `core/src/test/scala/P/measure/`, `voteFile` of `Kept`, the sets for judging in `prepare`.

**Interfaces:**
- Consumes: Task 2's.
- Produces: `Walks`, `Judges`, `SubjectList`, `Scores`, `Verdict` and the rest of `measure`, as in the reference tree. No command uses them yet.

- [ ] **Step 1:** Take the files. `git grep 'topics.cycle' -- bots/topics/core/src/main` finds nothing.
- [ ] **Step 2:** The two specs of the Review Focus: statements without the sets for judging, and from a cut dump.
- [ ] **Step 3:** Tests and checks as in Task 2. Fresh review, pull request "Topics: how good a list is, by Wikidata and by other wikis (2 of 5)".

---

### Task 4: Where clearly wrong articles come in (pull request 3)

**Files:** of `cycle`: `Alone`, `Beyond`, `Blame`, `Commons`, `Cuts`, `Discussions`, `Gaps`, `Judged`, `Leaks`, `Lines`, `Movement`, `Openings`, `Overlaps`, `Relation`, `Slide`, `Wrongs` and their specs and fixtures; of the command line `Finders`, `FindingTexts`, `WrongsText`, `DiscussText`, `WikiQuestion`, `Names`, `Opening`, and the commands `wrongs`, `leaks`, `gaps`, `overlaps`, `cuts` and `discuss`.

**Interfaces:**
- Consumes: Task 3's.
- Produces: `Blame.of(before: Decider, after: Decider): Blame`, and `Opening` of the command line, which Task 5 uses.

- [ ] **Step 1:** Take the files; add the commands and their part of the `README.md`.
- [ ] **Step 2:** The spec of the Review Focus: a rulebook without `concepts.tsv` and `foreign.tsv`.
- [ ] **Step 3:** Run each command on the kept data with the rulebook of `topic-metrics` (`--rules`). Expected: what the branch's own jar says; each under 15 s at `-Xmx4g`, `wrongs` for Філософія as measured before.
- [ ] **Step 4:** Tests, checks, fresh review, pull request "Topics: where clearly wrong articles come into a topic (3 of 5)".

---

### Task 5: Trying a change to the rulebook (pull request 4)

**Files:** the rest of `cycle` (`BookDifference`, `BookLines`, `RuleDifference`, `RulePairs`, `Tested`, `Trials`, `VerdictLog`) and of the command line (`Diff`, `EntryText`, `RulebookLock`, `RulesText`, `TestText`, `TrialsText`, `Trying`), the commands `test`, `accept`, `reject`, `diff` and `rules`; `.gitignore`'s line for the lock.

**Interfaces:**
- Consumes: Tasks 3 and 4's.
- Produces: the commands that Task 6 uses.

- [ ] **Step 1:** Take the files.
- [ ] **Step 2:** `git diff topic-metrics-merged -- bots/topics` shows only `bots/topics/rules/`, and what reviews of Tasks 2 to 4 changed; list these in the pull request.
- [ ] **Step 3:** `test --all` and `diff now {a copy of the rulebook} --blame` on the kept data. Expected: as the branch's jar says; `git status` clean after them. `accept` and `reject` are tried on a copy of the rulebook only.
- [ ] **Step 4:** Tests, checks, fresh review, pull request "Topics: a change to the rulebook tried, taken or refused (4 of 5)".

---

### Task 6: The rulebook after its first round (pull request 5)

Waits for the owner's answers to the 40 questions of the first round's paper (kept outside the repository, with its appendix).

**Files:** `bots/topics/rules/uk.wikipedia/`; `bots/topics/README.md` (one turn with its real output), the design's numbers.

- [ ] **Step 1:** Write the answers down, by number. If question 1 (two kinds of stop, "everywhere" and "from above") is answered yes, stop: it is a new behaviour and gets a short design and a pull request of its own before this one.
- [ ] **Step 2:** Measure again: today's tool, the newest complete run and its statements. Tell the owner any verdict that the new numbers turn round, before taking it.
- [ ] **Step 3:** `accept` and `reject` as answered, so that the log has a line for each.
- [ ] **Step 4:** Count what the lists of the 12 general subjects gain and lose, with the links to blame. Fresh review, pull request "Topics: ukwiki's rulebook after its first round (5 of 5)".
- [ ] **Step 5:** When it is merged, `topic-metrics` and `topic-metrics-merged` have nothing left that `main` lacks: show that, and ask the owner whether to delete them.
