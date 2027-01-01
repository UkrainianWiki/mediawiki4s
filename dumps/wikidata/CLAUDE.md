# dumps/wikidata

`dumpsWikidata`: the items and properties that chosen wikis use, taken from Wikidata's dump in one pass into a store on the disk. Decisions, the form of the files and known gaps are in [DECISIONS.md](DECISIONS.md), the first reasons in [the plan](../../docs/superpowers/plans/2026-12-29-wikidata-items-from-dump.md).

- `ItemDump` reads the dump entity by entity, also one that is still being downloaded; `ItemExtract` makes the store; `ItemStore.of` is the `EntitySource` of one wiki, for any number of threads.
- `IndexedDump` is the whole dump, packed anew in blocks of whole lines (`LineBlocks`, `DumpBlocks`) with an index beside it (`DumpIndex`); `KeptItems` holds what was read. `IndexedDump.of` answers as a store does: what both say of an entity that is not there is `AbsentEntities`' alone.
- `ItemLinks` are the links between all items, by property: `LineLinks` takes them from a line, by a `JsonWalk` over its bytes; `SortedRuns` sorts them on the disk; `ItemLinksWriter` makes the folder.
- `ItemDates` are the dates of items in the same folder, taken by the same `LineLinks`; `DateRuns` sorts them, `DateBlocks` has the form of their files.
- **What the store cannot know it leaves out of its answers, never `Missing`:** that is only for an entity which Wikidata does not have.
