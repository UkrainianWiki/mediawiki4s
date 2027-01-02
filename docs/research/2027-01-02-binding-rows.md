# Which rows make which answers: made-up rows through MediaWiki's code

Measured 2027-01-02 for [one way to make a binding](../superpowers/specs/2027-01-02-uniform-bindings-design.md), section 2. Made-up rows are given to the PHP that turns a row of the database into a row of the answer, and what comes out is counted. An experiment did this first; `scripts/binding-rows.sh` ([docker/README.md](../../docker/README.md#made-up-rows-through-mediawikis-code)) is the same as a tool. The note gives both, and what five public wikis said of the same keys.

## Conditions

- MediaWiki 1.47.1 from the image `mediawiki:1.47`, PHP 8.3.38, SQLite 3.46.1, no extensions. A container without a network, six CPUs of a computer with twelve.
- `logevents`, `recentchanges`, `usercontribs` and `allusers`. Readers: anonymous, an administrator (`sysop`) and a `suppressor`.
- **Two ways.** Rows given to `extractRowInfo`, which `allusers` does not have: 1,500 random rows, each changed in one column at a time to every value, and every pair of values on 12 of them. And real requests within PHP: each column of each joined row in the database changed to every value of its type, then pairs of the changes that the answer shows.
- The random numbers begin with a fixed seed, so a run repeats itself.

## The experiment

Of the 100 keys outside the log parameters, its facts agree with the files that an agent had settled from the PHP in [the trial](2027-01-02-binding-metadata-trial.md):

| Column | Agrees |
| --- | ---: |
| `prop` | 100 |
| type | 93; for 5 more the experiment showed no kind, only a number, which was read as `Long` |
| presence | 69; with one rule about 0 and `""`, 95 |

The two types that differ are `logpage`, where the experiment is right (`PageId`, not a number), and `centralids.local`, where it was misled: MediaWiki's own provider of central ids gives the local user id.

## The tool

| | `logevents` | `recentchanges` | `usercontribs` | `allusers` |
| --- | ---: | ---: | ---: | ---: |
| Keys, nested ones too | 22 | 35 | 23 | 53 |
| Possible rows | 176,316 | 208,847 | 119,035 | 18,295 |
| Impossible rows | 117,689 | 412,267 | 141,686 | 1,766 |
| Statements that ran | 60 of 60 | 92 of 92 | 52 of 52 | 77 of 77 |
| Outcomes of an `if` | 52 of 52 | 66 of 66 | 36 of 36 | 42 of 42 |
| Seconds | 69 | 150 | 66 | 83 |

`allusers` has one more statement and two more outcomes that no row can reach; its file names them with the reasons, and they are not counted here.

Installing the wiki takes 2 seconds, `check` of `logevents` 16, the whole self-test 7 minutes. These are times of a computer with little else to do. With other work `recentchanges` took 200 and 248 seconds, more than the three minutes at which the plan would leave out pairs; none was left out.

**Against the experiment:** the same 133 keys. Each is missing, null, 0, empty or `false` in the same way, but for the four states under "Impossible rows", and has the same JSON types (`registration` is a time or empty; the experiment called the empty text a type of its own). What differs was meant to:

- **`prop` has parts.** The experiment only listed the values that bring a key.

  | Key | Parts |
  | --- | --- |
  | `logevents`, `actionhidden` | <code>ids&#124;title</code>; `details` brings it in 819 of 972 rows |
  | `logevents`, `params` | `details` and <code>ids&#124;title</code> |
  | `logevents`, `suppressed` | <code>comment&#124;parsedcomment</code> and <code>ids&#124;title</code> and <code>user&#124;userid</code> |
  | `recentchanges`, `suppressed` | <code>comment&#124;parsedcomment</code> and <code>ids&#124;loginfo&#124;title</code> and `sha1` and <code>user&#124;userid</code> |
  | `usercontribs`, `suppressed` | `always` and <code>comment&#124;parsedcomment</code> |

- **`centralids.local` has no kind,** since the wiki's provider of central ids now gives the local id and an offset.
- **The coverage of `allusers`** counts the code that builds a row. The experiment counted the whole `execute`, most of which makes the query (102 of 136 statements).
- **The numbers of rows** differ: columns have a few values more, and the random rows are drawn in another way.
- **A change without a revision** is no longer taken for impossible in the requests of `recentchanges`, a fault that the experiment knew of. No state changed by it.

**Impossible rows.** Each rule names the place in MediaWiki that rules the row out, and the facts count what it took out. Only these states are in impossible rows alone: an empty `user` and `name`, an empty `title` in `usercontribs`, `logid` 0, a null `logtype` and `logaction`, and an empty `sha1` in `recentchanges`. No key is in them alone.

A rule holds only if imports and maintenance scripts keep to it too. The first rules looked at the code that saves an edit or a log entry, and some were false:

- **A log entry may have an empty type and an empty action.** `WikiRevision::importLogItem` writes what the XML has, and `rebuildrecentchanges` copies it, since the setting `LogTypes` has an empty type too. Tried with `importDump` and `rebuildrecentchanges`: both stood empty in `logging` and in `recentchanges`. So `type` and `action` of `logevents` and `logtype` and `logaction` of `recentchanges` can be empty.
- **A temporary name may have no account:** an import keeps such a name without an id.
- **The latest revision of a page may be 0:** the script `attachLatest` repairs such pages.
- **The parameters of an imported log entry** are those of the XML, with any revision in them.

The last three changed no state of a key.

**`check` on the trial's settled files** finds no difference in `allusers`, and ten in the other three that go back to three causes: `suppressed` of all three modules, and `actionhidden` and `params` of `logevents`, need prop values that the files do not name.

**Merged into the metadata files.** `recordBinding` made the files of the four modules anew, without what the trial had settled, and the result was compared with the trial's files: the same 100 keys.

| Column | Rows alone: settled | of them as the trial | open | Rows and a recording: settled | of them as the trial | open |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `prop` | 100 | 95 | 0 | 100 | 95 | 0 |
| type | 93 | 92 | 7 | 93, and 6 by the recording | 98 | 1 |
| presence | 94 | 90 | 6 | 98, and 2 by the recording | 96 | 0 |

What is open in the rows alone are seven numbers and times without a kind (`newlen`, `oldlen`, `size`, `sizediff`, `editcount`, `centralids.local`, `blockexpiry`), and the presence of the six numbers: whether 0 means none hangs on the type. `blockexpiry` stays open, as it is a time or a text that says there is no end. The rows and the recording contradict each other nowhere. No key of the trial is missing, and 22 are new: 20 in `allusers` (`recentactions`, `attachedwiki` and the parts of a block), and `userhidden` of `logevents` and `recentchanges`. The trial had taken that flag as read with the user, as the merge did at first, but the reader of a user looks at `anon` and `temp` only, so that a hidden user would have looked like any other. `recordBinding` now names each key that gets no line: `anon` and `temp`, the elements of arrays, and what is inside the log parameters.

Ten cells differ from the trial, and by the PHP the rows are right in nine:

| Cell | By the rows | In the trial | Right |
| --- | --- | --- | --- |
| `logevents.actionhidden`, prop | <code>ids&#124;title</code> | <code>details&#124;ids&#124;title</code> | rows: `details` brings it only for some entries |
| `logevents.params`, prop | <code>details&ids&#124;title</code> | `details` | rows |
| `suppressed` of `logevents`, `recentchanges` and `usercontribs`, prop | parts | alternatives, and `always` | rows: a value brings only its share |
| `logevents.logpage`, type | `PageId` | `Long` | rows |
| `logevents.logpage`, presence | `none-if-empty` | `optional` | rows: 0 where there is no page |
| `title` of `logevents` and `recentchanges`, presence | `none-if-empty` | `optional` | rows: an empty text means none |
| `recentchanges.sha1`, presence | `optional` | `none-if-empty` | the trial, for old rows: no code of 1.47 writes an empty hash, so the rows count it as impossible |

**`check` on the merged files,** with the trial's groups and the four cells that stayed open settled, finds no difference in any of the four modules: the three causes above are gone. It noted each file as checked, and `sbt generateModules` made four bindings of them that compile. That was a try; the files are not in the repository.

## Five public wikis

Counts from `commons.wikimedia.org`, `en.wikipedia.org`, `uk.wikipedia.org`, `crh.wikipedia.org` and `pl.wiktionary.org`, read on 2027-01-02 without an account, one request at a time. Only counts were kept. They settle nothing; they are a check of the trial's settled files.

| Module | Rows |
| --- | ---: |
| `allusers` | 28,659 |
| `logevents` | 184,732 |
| `recentchanges` | 34,923 |
| `usercontribs` | 20,527 |
| **all** | **268,841** |

- **None of 63 facts "always sent" was contradicted.** Two more had no row to test them.
- **Four types were, all inside log parameters:** `duration` is a number in 22 entries of `rights/blockautopromote`; `expiry` is also a text, or says that there is no end, in the logs of `stable`, in `logevents` and in `recentchanges`; `restrictions.namespaces` holds texts in 31 of 75 entries. So log parameters stay raw JSON.
- `registration` was empty for 141 accounts, which the files and the tool say too.
- Five optional keys were never missing: `comment`, `parsedcomment` and `user` of `recentchanges`, `size` and `sizediff` of `usercontribs`. The made-up rows show the cases.
- `logpage` and `pageid` differ in 57,827 of 184,457 entries, so they are two things.

## What is not reached

- **"Always" rests on the values chosen.** That every statement and both outcomes of every `if` ran makes it credible and does not prove it. Conditions in `?:`, `??`, `&&` and loops are not counted.
- **A block by the system** (`systemblocktype`, line 99 of `ApiBlockInfoHelper`) is never in the database, so no row of `allusers` reaches it.
- **Log parameters** are not opened: the design keeps them as one value of raw JSON. The experiment also ran the rows of MediaWiki's own formatter tests; the tool does not.
- **Older versions** were not read. Rows that 1.47.1 does not write count as impossible, though an old wiki may have them: an empty name of an actor or an account, an account named like an address, an empty title of a page, an empty hash of a text. `ActorStore::newActorFromRow` looks for an empty name, and the script `cleanupTitles` repairs titles that are not valid, so such rows are not out of the question. The reason of each such rule ends with "not known of older versions". A state that is `onlyImpossible` for such a reason (`user`, `name`, `title`, `sha1`) is a person's to judge.
- **Parts** are sought among sets of up to three prop values for a row, on 600 possible rows and the single changes of each scenario. `check` uses 600 others, drawn from another seed, and the same single changes, and not the pairs.
- **The column of a value** is the one that holds it and changes it, and only such a column gives a kind. A boolean has one only if it hangs on a single column, and a value computed from several has none.
- **Extensions** are not in the image. MySQL is not either: its texts in place of numbers were tried with the rows given to the method, with the same answers.
