# dumps/wikidata

`dumpsWikidata`: the items and properties that chosen wikis use, taken from Wikidata's dump in one pass into a store on the disk. Decisions, the form of the files and known gaps are in [DECISIONS.md](DECISIONS.md), the first reasons in [the plan](../../docs/superpowers/plans/2026-12-29-wikidata-items-from-dump.md).

- `ItemDump` reads the dump entity by entity, also one that is still being downloaded; `ItemExtract` makes the store; `ItemStore.of` is the `EntitySource` of one wiki, for any number of threads.
- **What the store cannot know it leaves out of its answers, never `Missing`:** that is only for an entity which Wikidata does not have.
