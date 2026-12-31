# The links between Wikidata's items, from the dump

Status: approved 2026-12-31; [the plan](../plans/2026-12-31-wikidata-links.md). To be built after [the whole dump with an index](2026-12-31-wikidata-dump-index-design.md).

## Why

The topics tool asks Wikidata's query service for "instance of" (P31), "subclass of" (P279) and a few other properties. The service cuts long answers, knows only today, and has to be asked again for each new property and each wiki. Analysis asks for a few properties of all items, which neither the store nor the index is made for.

**Goal:** which item has which item as the value of which property, for all items and all properties, from one pass over a dump; read by property in seconds.

**Not goals:** a query language; values that are no items; qualifiers and references; a fresher state than the dump's.

**What would make it a failure:** the topics tool gives other lists from it than from the service of the same day, and nobody can say why.

## How much it is

Of 7,938 items at 12 places of the dump of 2026-12-21: 18 statements an item, 9 of them with an item as the value. For all: 1.1 thousand million links, 11 GB as plain numbers, 3.5 GB packed.

## Approaches

| | For | Against |
| --- | --- | --- |
| **1. A file of links, property by property** (proposed) | one pass for every question later; any wiki; what is asked is read in seconds | 4 to 6 GB; a format of our own |
| 2. The tool's present statements' file, written from the dump | least code: only another source | a pass of 26 minutes for each wiki and each new property; useless to others |
| 3. Parquet, read by DuckDB | a format that others read, with SQL | a large library in Scala, or a program beside ours; can be written from 1 later |
| 4. A query engine over all of Wikidata | every question | hundreds of GB and days to load |

## The design

**A folder** `wikidata-{day}-links`: a file for each property, the links sorted by the item that has them, in packed blocks; and one table of contents with the number of links and the checksum of each file.

**A link** is an item, its value and its rank. Of the ranks there are two: *best*, which is what the query service calls `wdt:` (the preferred ones, or the normal ones when none is preferred), and *other*. Deprecated ones, "unknown" and "no value" are left out and counted.

```scala
val links = ItemLinks.open(folder)
links.of(property)                       // Iterator[(item, value)], the best ones, sorted by item
links.of(property, items: EntityNumbers) // only of these items
links.count(property)
```

**The topics tool** gets `prepare --wikidata {folder}`. `StatementSource` becomes a port with two answers, the service and the links, and all behind it stays: the same `Statements`, the same file, whose first line then also tells the source. The items with a page on a wiki are in the folder too, a file for each wiki, so that it needs neither the index nor the dump (changed when the plan was written: it was to come from the index's `itemsOn`). P361 (part of) can be taken then without asking anybody.

**The pass**: `ItemLinks.make(dump, folder, threads, told)` reads any `ItemDump`. It is a pass of its own, some half an hour, so that a mistake in one file does not cost the other.

## How it is checked

- Made-up items with every rank and kind of value; a script without our code on 100,000 real items.
- Against the service: P279 whole, and P31 of the pages of the Ukrainian Wikipedia, from the statements' files that are kept (of 24 December, three days after the dump). What differs is looked at by hand, a sample of 50: each has to be an edit of those days.
- The lists of the topics "Фізика" and two others from both sources.

## Open, for the owner

**Dates** (births, deaths, foundations) are the next kind of value that analysis asks for. They are left out here: they need a precision and a calendar beside the number. The format has a place for a kind, so they can follow when a report needs them.
