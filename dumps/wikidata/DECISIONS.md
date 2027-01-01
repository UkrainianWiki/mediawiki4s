# Decisions and known gaps of `mediawiki4s-dumps-wikidata`

A new decision or gap goes here. The reasons for the first ones are in [the plan](../../docs/superpowers/plans/2026-12-29-wikidata-items-from-dump.md), the
figures in [the note on real pages](../../docs/research/2026-12-29-wikitext-wikidata.md).

## What a store has

- **Entities whole**, byte for byte as their lines in the dump: every language, every wiki's page. A module that asked for what was cut would get nothing without a
  word.
- **Which:** those that the wikis' tables `wbc_entity_usage` name; what the merged ones among them lead to, one step; the items with a page on one of the wikis; and
  every property.
- **Names apart:** beside each entity stand its labels and descriptions in the languages that were chosen, and its pages on the store's wikis. A question for another
  language or wiki is not answered from there, so the entity is read whole.
- **Every number of the dump** is kept, as a bit, and every merged entity with what it leads to. So an entity is one of three: in the store; missing or merged; or
  left out, since the dump has it and the store does not.

## What is left out, and not told as missing

- What the dump has and the wikis did not use on the day of their tables: a page changed since may ask for it.
- **A number that the dump lacks and Wikidata's older tables have** as an entity of its own: it was merged or deleted in between. `About.unsettled` counts them. So
  is a page that redirects without a row that tells where.
- **A number above the last of Wikidata's tables**, of an item or a property, merged ones counted, which the dump lacks: it may have been made since. Up to there
  what neither has is missing, as numbers are given one after another.
- Without Wikidata's tables, every number that the dump lacks.
- **Of a dump that was cut short** every number, page and property that was not found.
- The dump's word goes before that of the tables: what it has as an entity is not merged.
- **A page without an item is told so as of the dump's day**: one that was linked since shows nothing of its item, and no problem tells it.
- **Pages on wikis that the store is not for are not known**, while the live source asks Wikidata about any wiki.

## Making a store

- **What cannot be right is refused before the dump is read:** the dump's file not there, a run of tables of another wiki than its name says, and tables in the place of
  Wikidata's without any entity. A `TableFile` does not say whose it is.
- **A name that no item links to is told, not refused** (`Progress.Linked` with 0): a new wiki may have no item yet.

## Reading a dump

- A file that ends too early gives what is whole of it, and `isWhole` is `false`. One that does not unpack in the middle, that is no list of entities or that goes on
  after its end is `DumpError.Damaged`, and no store is made. Whether damage is at the very end or the file was cut there cannot be told: it counts as cut.
- Entities of other kinds than items and properties (lexemes) are passed over.
- **No checksum of the file is compared**, and the library does not download it: [the README](README.md) tells how.

## The files of a store

- `items.bin` has the entities one after another, each packed apart from its names (`Deflater`); `index.bin` all else, and is held in memory: 12 bytes for each entity,
  title and label of a property, 8 for each merged entity, and a bit for each number.
- The lengths of an entity have a checksum of their own, which is compared before memory is taken by them. `items.bin` and `index.bin` are forced to the disk before the
  folder gets its name; its rights are those of any new folder.
- JSON is parsed as text and not as bytes: of bytes ujson 4.4.1 drops, or refuses, half of a character that takes two, which a name may have.
- Names are found by a hash of 64 bits and compared with the entity itself, so that two names with one hash are no mistake.
- **A store is whole or not there:** it is written in a folder `.mediawiki4s-*` beside its place and renamed. A folder that is there is never written over. A process
  that is killed leaves the folder, which is safe to delete.
- The index has a checksum, which is compared when the store is opened; each entity its own, compared when it is read. A store of another version of the format is
  refused: make it again.
- The order of the entities in the file changes from run to run, as several threads write it.
- A store is never changed: a newer dump makes a new one.
- **Each question is read from the disk and unpacked anew**, properties too; nothing is held between pages. Nearly every page reads some properties, so it was
  measured whether to keep them, which was to pay from 5% of a page's time on. On 200 articles of Ukrainian Wikipedia they took 3.5–5.1%, but only 0.8–1.0% to read
  them from the store. The rest is the renderer's parsing of the 6 whole ones that a page asks for on average, which a store that keeps their text would not save.

## The dump with an index

Why it is made so is in [its design](../../docs/superpowers/specs/2026-12-31-wikidata-dump-index-design.md).

- **The dump itself is what is read**, packed in frames of zstd that anybody can unpack, not a format of our own. Its text is the published one to the byte, also of a
  dump that was cut, whose unfinished last line stays at the end and is read by nobody.
- **A block ends with a line.** The line that brings it to its size ends it; one that is as long as a block is a block alone.
- **The size of a block is the caller's**, since it is room against time; the index has it, and all sizes are read alike. A dictionary for small blocks was left out: other
  programs could not read the file without it.
- **zstd-jni** has the native code of zstd for the usual systems in its jar (6.6 MB). The one library without native code that was compared cannot pack at level 9, and takes
  twice as long to unpack. A system that it has no code for cannot read a dump packed with zstd; bzip2 and stores go on without it.
- **The index stays on the disk** and is read through the system's cache of files, where one of the whole dump would take 1.9 GB of memory. Only its head is in memory:
  names of wikis and their places, and what is unsettled.
- **All wikis' titles are in one file**, one wiki after another, sorted by their hashes, as the labels of properties are. A hash that is found is compared with the item itself.
- **Opening takes the head and the other files of one index**, also when a new one takes the place of the old meanwhile: the head is compared again when all are open.
- **Opening reads the head alone**, which has a checksum, the lengths of the other files, and the length and the last bytes of the dump that it is of. A byte that changed in
  the other files is found by `check()`; until then it may hide an entity, or lead to a block that does not have it, which is `Damaged`.
- **What was read is kept item by item**, not block by block: what a page asks for is spread over the whole file. Names are kept apart from whole items, in the languages and
  wikis that were asked for. What was merged in between, or is left out, is told as a store tells it.
- **What several threads ask for at once is read by one**, and the others wait. If it fails or is interrupted, they read by themselves.
- **The dump gets its place before the index**, and is packed to its end when it is there. `make` writes over neither. A process that is killed leaves a folder `.mediawiki4s-*`,
  which may be deleted, and between the two a dump without an index, which `IndexedDump.index` makes.
- **Of two that make one target at once the first keeps it**, and the other fails: the finished dump gets its name as a second name of the file (a hard link), which the system
  refuses when the name is taken, and a folder never takes the place of one that has files. There is no claim beforehand, which a killed process would leave behind, so the
  second learns of it only at its end. On a disk without hard links the name is looked for just before the file is moved, and a dump that comes in that moment is lost.
- **A dump is whole when its closing bracket was read**, for `make` and `index` alike: `About.isWhole` tells of the text that the packed file has, and not of how the published
  one was packed. A published file that is cut or damaged behind the bracket so gives a whole dump, whose last bytes were then compared with no checksum of that file.
  `ItemDump` and the store, which read the published file itself, are stricter: for them it is a cut one.
- **An index is made again from the packed file alone**, by the code that makes the first one, and is the same to the byte. Only a file of frames that tell their length and
  end with a line is taken: others are the published dump or somebody's copy, whose frames cannot be read apart. The old index is set aside only when the new one is whole; a
  process that is killed between the two leaves none. What has that name and is no index is not touched, looked at again just before it would
  be set aside; an index is a folder with regular files of our names alone, so links and folders in it are never followed or deleted.
- **The size of the blocks is found by their lengths** then, since the packed file does not say it: the power of two that fits, else some bytes more than it was. Only `about` tells
  it, nothing is read by it.
- **Too little memory is refused at the start** where the tables of merged entities tell the numbers, by the pages of numbers and a quarter more. Too large blocks for the memory
  fail in the first minutes, without a check of their own.
- An entity that the dump has twice is found at its first line, also when one block has both; the titles and labels of the second are passed over.
- Packing reads the published file and writes the new one at the same time, so both need room.

## The links between items

Why there is such a folder is in [its design](../../docs/superpowers/specs/2026-12-31-wikidata-facts-design.md).

- **The best links are those of `wdt:`**, so that an answer is that of the query service. A preferred value that is unknown, none or no item still makes the normal ones others, and
  leaves no best link at all.
- **A line is walked, not parsed**, since a pass goes over the whole text: what is not looked at is only skipped by its brackets and texts. Where it is looked at and is not as
  Wikidata writes it, a link that nobody misses would be lost, so the dump is `Damaged` and nothing is made. So it is
  where an item lacks its field for statements or pages, which each has, also with nothing in it, and where a value lacks its data or its type. The number of the line is told, and nothing of the item.
- **A value of a kind that is not known is no link**, whatever is in it: only that of an entity is read.
- **Only the links that items have.** Those on the page of a property would mix the numbers of properties with those of items.
- **What is left out is counted** where the property takes items as values. Values that are properties, lexemes and the like are counted by themselves (`otherEntities`).
- **Links are sorted in runs on the disk** and then joined, so memory does not grow with the dump: some 32 million wait in it at a time. Until the end the runs are on the
  disk beside the folder, packed less tightly: about twice its size, by a small part of the dump (3.70 MB for 1.77).
- **A file for each property**, the best links first and after them the others, in blocks of 65,536 that are packed with zstd and have its checksum; a file with the items of each
  wiki; and `links.bin` with the counts and the checksum of each. A property has a kind of its values there: items, or [dates](#the-dates). Opening looks at the length of
  each file; `check()` reads all.
- **A wiki's name goes into the name of a file**, so one with anything but small letters, digits, `_` and `-` is refused.
- An item that the dump has twice counts by its first line; its statements that are left out may be counted twice.
- The folder is whole or not there, as a store is.

## The dates

Why they are in the links' folder is in [their design](../../docs/superpowers/specs/2026-12-31-wikidata-dates-design.md).

- **The year as it is written, never converted**: in the date's own calendar, 1 BCE as -1. What the query service says otherwise the README tells. A year is a `Long`, as Wikibase writes
  the age of the universe too.
- **Only the two calendars that Wikibase supports.** A date of another is left out and counted, as is a value that is no date. Neither is `Damaged`, unlike a link without its data: the
  dump's JSON is whole then, and the count tells of it. JSON that cannot be walked over still ends the pass.
- **The dump escapes the slashes** of a calendar's address (`http:\/\/`), so both spellings are compared.
- **One date for an item and a property**, when two differ only in what their precision does not reach: the first is kept, as one of the best if any of its statements is, and as uncertain
  if any says so.
- **One bit for the qualifier P1480**, whatever it says, and no other qualifier. The bounds of an unknown date (P1319, P1326) wait until something asks for them.
- **Sorted by year, and by item within it, both ranks together**, in `T{property}.bin`. There is no second file by item: the whole file of a property is read fast enough for that question, and
  it would take as much room again.
- **The table of the blocks' first years has a checksum of its own**, and each block read by it must begin with the table's year: a changed byte could otherwise hide a block from `in`, and nobody
  would know.
- **A year may begin several blocks**, and stand at the end of the one before them, so a range is read from the last block that begins with an earlier year.
- **A property whose statements were all left out** has a file with an empty table, so that `leftOut` can tell of it; `properties` leaves it out.
- **Links and dates wait in memory together**, as many as links alone did before.
- **`links.bin` is of version 2**; a folder of version 1 is refused, not read without its dates, which would look like a dump that has none.

## Known gaps

- `IndexedDump` lets go of the index's files only when Java's memory is cleaned, not at `close`: Java 21 has no other way for a file that is mapped.
- Which items use an item or a property is not in the index.

- Lexemes, media files and entity schemas are not there, as in the renderer.
- Two properties with one label in one language, which Wikidata does not allow: one of them is given.
