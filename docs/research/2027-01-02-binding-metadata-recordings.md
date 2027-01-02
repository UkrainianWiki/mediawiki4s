# What a recording settles by itself: six modules

Measured 2027-01-02 for [the metadata of a module's answer](../superpowers/specs/2027-01-02-binding-metadata-design.md). `recordBinding` merged the recordings of six modules into new files, and each settled cell was compared with MediaWiki's PHP. The blind trial of four other modules, which comes next, is to be compared with these numbers. The rules are in [the plan](../superpowers/plans/2027-01-02-binding-metadata.md#task-3-recording-into-a-file).

## Conditions

- MediaWiki 1.47 in the test container, fresh, with the states that the response oracle seeds. Readers: anonymous, an administrator (`sysop`) and a `suppressor`.
- The modules of `query`: `allimages`, `blocks`, `filearchive`, `protectedtitles`, `querypage` and `watchlist`, none of which had a binding.
- The PHP read is that of 1.47, the log formatters and the file metadata that of 1.47.1.
- A cell is a line's `group`, `prop`, `type` or `presence`: 612 in all. Right: settled, and the PHP does not contradict it. Wrong: settled, and it does. Open: `?`, with a suggestion or without.
- The rules were corrected on these same six modules, so the last column says how the rules do where they were made, and not how they do elsewhere.

## Result

Right / wrong / open, with the errors of every stage counted as they are known now:

| Column | Rules as planned | Own reading | `falseSeen` | First review | Second review |
| --- | ---: | ---: | ---: | ---: | ---: |
| `group` | 124 / 0 / 29 | 124 / 0 / 29 | 124 / 0 / 29 | 124 / 0 / 29 | 124 / 0 / 29 |
| `prop` | 152 / 1 / 0 | 151 / 0 / 2 | 151 / 0 / 2 | 151 / 0 / 2 | 148 / 0 / 5 |
| `type` | 107 / 9 / 37 | 107 / 2 / 44 | 107 / 2 / 44 | 85 / 2 / 66 | 85 / 2 / 66 |
| `presence` | 35 / 4 / 114 | 35 / 3 / 115 | 36 / 3 / 114 | 8 / 0 / 145 | 8 / 0 / 145 |
| **all** | **418 / 14 / 180** | **417 / 5 / 190** | **418 / 5 / 189** | **368 / 2 / 242** | **365 / 2 / 245** |

The last stage by module:

| Module | Right | Wrong | Open |
| --- | ---: | ---: | ---: |
| `allimages` | 89 | 1 | 54 |
| `blocks` | 70 | 0 | 38 |
| `filearchive` | 62 | 1 | 41 |
| `protectedtitles` | 20 | 0 | 16 |
| `querypage` | 6 | 0 | 10 |
| `watchlist` | 118 | 0 | 86 |

- **The two wrong cells** are the type of `sha1` in `allimages` and `filearchive`. It is settled as `String`, and both modules write the hash with `base_convert`, which gives `false` for an empty one, as an old row can have. No seeded row is like that. There is no rule for it: a recording cannot show a state that was not seeded.
- **Doubtful, counted as right:** the type of `metadata[].name` in the same two modules. It is a text in every seeded file, and the key of a list that each file format fills in its own way.
- A file merged again from the same recording, twice more, stays the same byte for byte.

## What was corrected

Each correction was made in the rules, with a made-up recording in the spec, never in a file.

1. **Own reading of the six files.** Settled before, only suggested since: a text whose values are names of one kind (`by`, `name`), the types under a value of two JSON types (`metadata[].value`), the prop values of a flag (`suppressed`), and a flag in a nested object (`logparams.cascade`). A plain number's 0 no longer suggests "none".
2. **`falseSeen`.** The oracle records whether a key was ever `false`. A boolean that is `true`, `false` or missing is `optional`, and no `flag`.
3. **First review.**
   - An id, a text or a time that some state lacks is only suggested as `optional`, since 0 or an empty text may mean none too. `userid` in `watchlist` and `filearchive` had been settled wrongly, and so had `archivename` in `filearchive`. This is where most of `presence` was given up.
   - Types in an object whose keys differ between rows (`logparams`, `extmetadata`) are only suggested, which is where most of `type` was given up.
   - `always` is only suggested for the `prop` of a module with one prop value.
   - A note keeps what had left a cell open, so that a later recording that shows less does not settle it, and a contradiction is reported each time.
4. **Second review.**
   - A note has each label once. Two remarks `seen` in the note of a `watchlist` key had made the second merge of the same recording change the file, and an earlier "0 or empty" could be forgotten. That merging again changes nothing had been checked by the counts, not by the bytes.
   - A suggested `always` keeps the prop values that were seen to bring the key, and a later recording that shows fewer does not settle those.
   - Where some prop value brought no key at all, the prop values of the others are only suggested. None of the six files changed by it.
   - A boolean that was never `false` has its prop values only suggested, also when every row has it. This opened three right cells, `comment`, `content` and `user` of `logparams.new`.
   - Elements that were arrays are remembered as such.
   - A `false` in the answer to one of MediaWiki's examples counts too. The recordings of the six are the same with it.

## What was seen of the trial's modules

The trial is blind for `allusers`, `recentchanges`, `logevents` and `usercontribs`, and the rules were not shaped on them. Some facts were seen before it all the same:

- While the oracle's JSON was extended, before there were any merge rules: the names of the block keys of `allusers`, which kinds the page ids of `recentchanges` and `logevents` matched, and the first lines of `id-keys.tsv`, up to those of `allusers` and `backlinks`.
- One reviewer's check of the JSON's form read the names and the kinds of the facts in the four trial recordings. No rule came from it.
