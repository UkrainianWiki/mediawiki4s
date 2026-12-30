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

## The files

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

## Known gaps

- Lexemes, media files and entity schemas are not there, as in the renderer.
- Two properties with one label in one language, which Wikidata does not allow: one of them is given.
