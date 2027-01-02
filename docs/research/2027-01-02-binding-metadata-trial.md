# The trial of generated bindings: four modules that have one

Measured 2027-01-02 for [the metadata of a module's answer](../superpowers/specs/2027-01-02-binding-metadata-design.md#5-the-trial-and-the-decision), after the plan's [task 6](../superpowers/plans/2027-01-02-binding-metadata.md#task-6-the-trial). The note gives the figures and the limits that the design had set. It recommends nothing.

## In short

| Limit of the design | Result | Met |
| --- | --- | --- |
| No cell that the recording settled is wrong | 4 of 411 are wrong; 148 of the 411 have no right or wrong, so 4 of 263 | no |
| At least three quarters of the cells need no person | 411 of 664, 62% | no |
| The existing specs pass with only the irregular parts by hand | Not with the files as they were settled: core's tests did not compile (154 errors), and one module was not generated. They pass after 41 cells, 68 lines and 3 `default` heads of the metadata and 3 places of the generator were changed | only after the corrections |

Code written by hand went from 418 lines to 169. 117 lines of metadata came in its place, and the hand-kept text as a whole grew from 33 KB to 45 KB.

## Conditions

- `allusers`, `recentchanges`, `logevents` and `usercontribs`, with their own lines of `id-keys.tsv` hidden. MediaWiki 1.47 in the test container, fresh; readers anonymous, `sysop` and `suppressor`. The PHP read is that of 1.47.1. Scala 3.9.0, sbt 1.13.1, Java 21.
- The recordings (`recorded/`) were committed before anything was compared, and no rule of the merge was changed after them. An agent without the repository settled the open cells from the PHP; its files (`settled/`) were committed unchanged before the first comparison. All are in `codegen/src/test/resources/bindings/trial/`.
- **The settling agent** reports that it opened nothing outside its folder. That is its own word; nothing else was measured. All 253 open cells were settled.
- **Who judged the cells.** One agent, which had also written the generator, compared each cell with the binding of `main` and read the PHP. It knew both answers, so this half is not blind, and "right" means that a second reading of the same PHP agrees. No cell of a state that was not seeded was tried against a wiki.
- **What was seen of the four before the recording:** names of some of their keys and the kinds of their page ids, and that `usercontribs` reads its user in its own way. One rule of the generator may fit the trial: a class gets the suffix `Value` where it would have the name of the parameters' class, which also covers a key `params`, known from the log. In the end nothing used it.

## The cells

A cell is a line's `group`, `prop`, `type` or `presence`. A group is a choice of names and the PHP has no answer, so a group is neither right nor wrong. `judged.tsv` has every cell with both comparisons.

### Against the PHP

| Module | Recording: right / wrong | Recording: groups | Source: right / wrong / undecided | Source: groups |
| --- | ---: | ---: | ---: | ---: |
| `allusers` | 55 / 1 | 25 | 30 / 1 / 0 | 4 |
| `logevents` | 68 / 2 | 48 | 83 / 0 / 0 | 3 |
| `recentchanges` | 93 / 0 | 59 | 98 / 0 / 1 | 5 |
| `usercontribs` | 43 / 1 | 16 | 22 / 0 / 0 | 6 |
| **all** | **259 / 4** | **148** | **233 / 1 / 1** | **18** |

| Column | Recording: right / wrong | Source: right / wrong / undecided |
| --- | ---: | ---: |
| `prop` | 155 / 1 | 10 / 0 / 0 |
| `type` | 81 / 2 | 83 / 0 / 0 |
| `presence` | 23 / 1 | 140 / 1 / 1 |

The wrong ones:

- `logevents`, `logpage`: the type `Long` is a `PageId`, and the presence `optional` is none by 0 too. An entry about no page has 0, so a caller would get `Some(0)`.
- `usercontribs`, `suppressed`: the prop `always`. A hidden comment counts only when `comment` or `parsedcomment` is asked for; the text and the user always do. The only suppressed row that was seeded hides its user too, and the format cannot say "always, and more with these".
- `allusers`, `centralids.local`: the type `Long` is this wiki's user id (`LocalIdLookup`). The presence `always`, settled from the source, is wrong with it, since 0 stands for a user that the reader may not see. The agent said so; the settled type left it no other choice.
- Undecided: `recentchanges`, `logid` is `optional`. MediaWiki itself always passes the id, but its default is 0, and our binding reads 0 as none.

The agent had found the contradictions of `logpage`, `suppressed` and `centralids.local` itself.

**How much the 62% says.** The groups count as settled though they are only a default (a key's group has the name of its prop value). Without them the recording settled 263 of 498 cells, 53%. The 33 keys inside the log parameters are in the count twice, 264 cells, half of them settled. Without these it is 279 of 400, 70%.

### Against our bindings

80 of the 166 keys have a field in ours.

| | Same | Same reading | Wider | Differs | Name only | Not in ours |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Recording, without groups | 145 | 0 | 3 | 2 | | 113 |
| Source, without groups | 75 | 10 | 0 | 5 | | 145 |
| Groups, both | 60 | | | 2 | 18 | 86 |

- **Differs (7):** `logpage` twice, where ours is right. `blockedby` is an `Actor` in the file, and a `UserName` in our `UserBlock`; `actionhidden` and `suppressed` of `logevents` also come with `details`; `commenthidden` of `usercontribs` also comes with `parsedcomment`: there the file is right. `logid` is the undecided one.
- **Wider (3):** right by the PHP, but less than ours says: the kind of a change is a text, not our closed `ChangeType`, and the log parameters are any JSON, not an object.
- **Same reading (10):** booleans that the PHP always writes. Ours also takes a missing one as false.
- **Groups that differ (2):** `commenthidden` is in the group `comment`, in ours in one of its own and in `visibility`. Four fields differ in the name only (`kind` twice, `newPage` twice).
- **In ours and never in a file:** `userhidden` twice, which the format leaves out beside a user with flags, and `recentactions` of `allusers`, which comes only with `auactiveusers`, a parameter the recording does not set.
- **In the files and not in ours, 86 keys:** 66 log parameters, 14 of `allusers` (most of them of the block, whether it is partial among them) and 6 of `usercontribs`.
- **In the PHP and in neither:** `attachedwiki` and `blockcomponents` of `allusers`, `cascade` in a protection's `details`, `actions` and `createpagenamespaces` in a block's `restrictions`, and the parameters of most other logs (move, rights, import, merge, tag).

## The code

### First count: the files and the generator as they were

- `usercontribs` was not generated: the generator refuses a group called `size`, a member of every named tuple. A group is no field, so the refusal is a fault of the generator.
- The other three were generated, and core's main code compiled with each public object as a bare export.
- Core's tests did not compile: 154 errors in 8 files, `SelectedListsSpec` 126 of them. Most follow from a few missing names (`visibility`, `changetype`, `type`, `identity`, `active`, `Change`). So no spec ran. The packs, `apidocs` and the bots were not tried in this state.
- **The log parameters lost data.** The generated class has the 16 parameters of the file, and nothing keeps the rest: of a move the target is gone, which the popular bot needs.
- **The group `hidden` misled.** Selected alone, it asks for `details` only. A hidden user or comment then reads as not hidden.

### Second count: after corrections

| State | Compiles | Core's specs | `apidocs` | `extWikimedia`, `examples` | Oracle with the container |
| --- | --- | --- | --- | --- | --- |
| First | 154 errors | not run | not run | not run | not run |
| First corrections | all, bots too | 3 of 1791 fail | 1 of 260 fails | pass | not run |
| Second corrections | all, bots too | pass | pass | pass | 3 of 53 fail, 19 findings |
| Last | all, bots too | pass | pass | pass | pass |

The specs that failed on the way:

- `UserModulesSpec`: a missing flag must read as false; the file says `always`.
- `BindingStyleSpec`: an error of the compiler named the parameters' class in the package `generated`.
- `IdKeyCheckSpec`: `centralids` looks like an id.
- `TypedBindingsSpec`: selections that the table of `apidocs` does not list; the table got lines for them, which were taken back when the selections were left out.
- `ResponseOracleSpec`: 8 findings because `recentchanges` required what the answer to an anonymous reader lacks or what its table has as false by value, and 11 because the generated bindings read keys that its tables have as unread.
- `BindingCodeSpec`, a spec of the generator: a fault in one of the corrections, put right since. The generator's 841 specs pass in the last state, and so does the lint.

**Every correction, by what it is:**

| Kind | What |
| --- | --- |
| Metadata, a fact that was wrong | 5 cells: those named above |
| Metadata, against the PHP or beyond it, for a spec | 11 cells: ten booleans from `always` to `flag`, `logid` to none by 0 |
| Metadata, order or extent of `prop` | 4 cells: the first value is the one that is asked for, so `title` had to come before `comment` and `details` |
| Metadata, type | 2 cells: the log parameters as an object without classes |
| Metadata, names and groups | 19 cells, and 3 `# default` heads |
| Metadata, lines | 66 taken out (the log parameters), 2 added (`userhidden`) |
| Generator | a group may be called as a tuple's member; a type `Object`; the parameters' class is named through the public package |
| Irregular, by hand | below |

The 66 lines taken out held 132 of the 253 cells that the agent had to settle.

The corrected files are in `corrected/`. The changed generator and bindings are not in the repository.

### What stays by hand, and why

- `allusers`: `active` (a row of its own), the block as a `UserBlock` shared with `list=users`, the declared keys.
- `logevents`: `visibility`, which joins flags that are also offered singly, and `suppressed`, which must be private.
- `recentchanges`: the same two, `ChangeType`, and `Change` with its reading. Because `changetype` is by hand, `default` and the three entry points are too.
- `usercontribs`: `byUser`.
- **Left out of the public objects by hand,** so that no spec or table had to change: `hidden`, `centralids`, `blockinfo` and `default` of `allusers`; `hidden`, `suppressed`, `parsedcomment` and `patrolled` of `usercontribs`. With them the bindings would offer more than ours do, and the tables of the oracle and of `apidocs` would need about a dozen lines changed.

### Lines

| Module | By hand before: all / code | By hand after: all / code | Metadata: lines / notes | Generated |
| --- | ---: | ---: | ---: | ---: |
| `allusers` | 91 / 47 | 73 / 33 | 33 / 29 | 244 |
| `recentchanges` | 322 / 173 | 199 / 107 | 35 / 32 | 251 |
| `logevents` | 192 / 103 | 50 / 11 | 23 / 19 | 203 |
| `usercontribs` | 150 / 95 | 44 / 18 | 26 / 22 | 189 |
| **all** | **755 / 418** | **366 / 169** | **117 / 102** | **887** |

- The rest of "all" is scaladoc and blank lines. Models and readers outside these files (`UserBlock`, `ActiveUser`, `Users`, `BindingSupport`) did not change and are not counted.
- A line of metadata is long. By size, the hand-kept text was 33.3 KB; now it is 16.2 KB of Scala and 28.9 KB of metadata, of which 22.5 KB are notes. A part of the notes are the recording's own remarks.

### Where a generated binding is worse for its user

- **Scaladoc.** Ours says what a field means and when it is `None`. The generated one repeats the notes: names of PHP classes and methods, and for some fields nothing. The lines saved above are partly this text.
- **Types.** A text in place of a closed enum, unless that part is by hand.
- **Order.** Fields are in the order of the keys (`old_revid`, `pageid`, `rcid`, `revid`), where ours puts the row's own id first. It shows in every row type that the compiler prints.
- **Names.** Without our names as a model the agent chose others (`kind`, `contribution`, `hidden`). They are no worse in themselves, but they have to be decided by somebody.
- **Strictness.** A boolean that the file has as `always` fails a row that lacks it, as an older wiki's or a refused reader's would.

Where it is better: it reads keys that ours leave out, `commenthidden` comes with its comment, and the place in the PHP is noted for most fields.

## Findings about the bindings of `main`

None was changed here, and none gives a wrong value for what it documents.

- `UserBlock.by` is a `UserName`, also for a blocker of another wiki (`{prefix}>{name}`), whom the key is read as an `Actor` for.
- `UserBlock` does not tell a partial block from one of the whole site, nor the other limits of a block.
- `UserContribs` has no field for `texthidden`, `userhidden`, `suppressed`, `patrolled`, `autopatrolled` and `parsedcomment`.
- `LogEvents.actionhidden` and `suppressed` do not know that `details` brings them for an entry with parameters. `visibility` asks for `title` anyway, so nothing is missed.

## Time

- The recording took 2 min 9 s. One run of the oracle with its specs took about 3 min, and the checks of one state without it about 5 min.
- From the freeze to the last passing state of the code went about 45 minutes, for an agent, with the corrections, the builds and the reading of the PHP. The time of the settling agent and the tokens of either were not measured.
- Nothing was measured of how long a person needs, for a binding by hand or for the metadata.

## Run it again

`recordBinding` writes the recordings ([codegen/CONTRIBUTING.md](../../codegen/CONTRIBUTING.md)). The comparison is not a spec of the repository, since it holds only for these files. To repeat the code's part, put the files of `settled/` or `corrected/` in `codegen/src/main/resources/bindings/core/` and run `sbt generateModules`; `corrected/` needs the changes of the generator named above.
