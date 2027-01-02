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
| type | 98 |
| presence | 69; with one rule about 0 and `""`, 95 |

The two types that differ are `logpage`, where the experiment is right (`PageId`, not a number), and `centralids.local`, where it was misled: MediaWiki's own provider of central ids gives the local user id.

## The tool

| | `logevents` | `recentchanges` | `usercontribs` | `allusers` |
| --- | ---: | ---: | ---: | ---: |
| Keys, nested ones too | 22 | 35 | 23 | 53 |
| Possible rows | 140,169 | 200,108 | 109,752 | 18,251 |
| Impossible rows | 153,836 | 421,006 | 150,969 | 1,810 |
| Statements that ran | 60 of 60 | 92 of 92 | 52 of 52 | 77 of 78 |
| Outcomes of an `if` | 52 of 52 | 66 of 66 | 36 of 36 | 42 of 44 |
| Seconds | 66 | 140 | 65 | 84 |

Of these seconds the rows given to the method take 12, 41 and 14, beside the requests. Installing the wiki takes 2 seconds, `check` of `logevents` 16 to 19, the whole self-test about 7 minutes. No module takes three minutes, so no pair was left out for time. A second run, with other work on the computer, gave the same counts in 67, 200, 93 and 84 seconds.

**Against the experiment:** the same 133 keys. Each is missing, null, 0, empty or `false` in the same way, and has the same JSON types (`registration` is a time or empty; the experiment called the empty text a type of its own). What differs was meant to:

- **`prop` has parts.** The experiment only listed the values that bring a key.

  | Key | Parts |
  | --- | --- |
  | `logevents`, `actionhidden` | <code>ids&#124;title</code>; `details` brings it in 823 of 977 rows |
  | `logevents`, `params` | `details` and <code>ids&#124;title</code> |
  | `logevents`, `suppressed` | <code>comment&#124;parsedcomment</code> and <code>ids&#124;title</code> and <code>user&#124;userid</code> |
  | `recentchanges`, `suppressed` | <code>comment&#124;parsedcomment</code> and <code>ids&#124;loginfo&#124;title</code> and `sha1` and <code>user&#124;userid</code> |
  | `usercontribs`, `suppressed` | `always` and <code>comment&#124;parsedcomment</code> |

- **`centralids.local` has no kind,** since the wiki's provider of central ids now gives the local id and an offset.
- **The coverage of `allusers`** counts the code that builds a row. The experiment counted the whole `execute`, most of which makes the query (102 of 136 statements).
- **The numbers of rows** differ: columns have a few values more, and the random rows are drawn in another way.
- **A change without a revision** is no longer taken for impossible in the requests of `recentchanges`, a fault that the experiment knew of. No state changed by it.

**Impossible rows.** Each rule names what in MediaWiki rules the row out, and the facts count what it took out. Only these states are in impossible rows alone: an empty `user`, `name`, `type` and `action`, an empty `title` in `usercontribs`, `logid` 0, null or empty `logtype` and `logaction`, and an empty `sha1` in `recentchanges`.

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
- **A block by the system** (`systemblocktype`, line 99 of `ApiBlockInfoHelper`) is never in the database, so no row of `allusers` reaches it, and its coverage can't be whole.
- **Log parameters** are not opened: the design keeps them as one value of raw JSON. The experiment also ran the rows of MediaWiki's own formatter tests; the tool does not.
- **Old data** that no code of 1.47 writes, as an empty `sha1`, counts as impossible. A person has to know of it.
- **Parts** are sought among sets of up to three prop values for a row, on 600 possible rows and the single changes of each scenario. `check` uses the same rows, and not the pairs.
- **The column of a value** is the one that holds it and changes it. A boolean has one only if it hangs on a single column, and a value computed from several has none.
- **Extensions** are not in the image. MySQL is not either: its texts in place of numbers were tried with the rows given to the method, with the same answers.
