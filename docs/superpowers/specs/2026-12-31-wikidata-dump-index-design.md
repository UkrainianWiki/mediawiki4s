# The whole Wikidata dump with an index

Status: approved 2026-12-31; [the plan](../plans/2026-12-31-wikidata-dump-index.md).

## Why

`ItemStore` has the items that chosen wikis use, and has to be made again for every other wiki. The renderer is checked on many wikis, and an item that a page began to use after the tables' day is not in the store. The dump has every item, but as one packed stream nobody can look up an item in it.

**Goal:** any item, property or page title of any wiki, read from a copy of the dump on this computer in a few milliseconds, by the same interface as the store (`EntitySource`).

**Not goals:** newer items than the dump's; search in the items; in place of the store, which is a tenth of the size and faster.

**What would make it a failure:** a file that only our library can read; an item told as missing that the dump has.

## What was measured (2026-12-31, i7-8700K, SSD, the dump of 2026-12-21)

- The copy packed with zstd at level 9 has 97.8 GB in 6,998 frames of up to 256 MiB of text. To read one item, up to a whole frame is unpacked: about half a second.
- 200 articles of the Ukrainian Wikipedia ask for 120 items each on average, nearly all for their names only; half of the articles ask for 3 or fewer, one for 629. **Together they ask 23,937 times for 1,515 different items.** After 150 pages a new one needs 5 that were not read before.
- To make the HTML of such an article takes 0.2 s of one thread in the middle, 0.35 s on average, all else included.
- Names kept apart from the items would take 6 to 7 GB in nine languages, 22 to 35 GB in all.
- One place of the disk is read in 0.35 ms.

| Blocks, each a frame of whole lines | Size against one large block | with a trained dictionary of 1 MB |
| --- | ---: | ---: |
| 64 KB | 138–144% | 118% |
| 256 KB | 123–125% | 114% |
| 1 MB | 111–112% | 108% |
| 4 MB | 104% | – |

A block of 4 MB is unpacked in 3.4 ms by [zstd-jni](https://github.com/luben/zstd-jni) and in 7.9 ms by [aircompressor](https://github.com/airlift/aircompressor), once the JVM is warm.

## Approaches

| | For | Against |
| --- | --- | --- |
| **1. Blocks of 1 MB, and an index beside the file** (proposed) | any program for zstd reads the file; one item in about 1.2 ms, a page's 120 in some 0.15 s when nothing was read before | 109 GB; the dump is packed once more |
| 2. The copy as it is, and an index | nothing is packed again | half a second an item, a minute a page |
| 3. Blocks of 64 KB with a dictionary | an item in 0.4 ms | 115 GB, and nobody reads the file without the dictionary |
| 4. A store of every item | the code is there | larger than the dump: `Deflater` packs each item alone; a format of our own |
| 5. A database (RocksDB, SQLite) | no index to write | a large native library, days or a second copy to fill it, a format of its own |

**The size of the blocks is the caller's**, 1 MiB when nothing is said, from 64 KiB to 256 MiB. The README has the first table above with the time of one item, so that a reader can choose: smaller blocks for many different items, larger ones for room on the disk. The index holds the size, and a file with any reads the same.

## The design

**The file** `wikidata-{day}-all.blocks.json.zst`: the dump's text, byte for byte, in frames of whole lines, each ended by the line that brings it to the size of a block. `zstd -dc` gives the dump back.

**The index** `wikidata-{day}-all.blocks.json.zst.index`, a folder beside it, read through the system's file cache and not held in the memory of the process:

| Part | Holds | Size |
| --- | --- | ---: |
| blocks | where each frame begins | 14 MB |
| items | for each number the block that has it, or none | 0.6 GB |
| titles, one file a wiki | the hash of each title and its item, sorted | 12 bytes a page: 23 MB for the Ukrainian Wikipedia, some 1.6 GB for all wikis (1.1 pages an item) |
| labels | the hash of each property's label in each language | a few MB |
| merged | what each merged item leads to, when Wikidata's tables were given | 40 MB |

- An item is found in its block by the `id` at the beginning of its line; a title or label is compared with the item itself, so two with one hash are no mistake, as in the store.
- **What was read stays in memory, item by item and not block by block**: the items of a page are spread over the whole file, so a block kept has little else to give. Names are kept apart from whole items, since they are small and asked for most: 64 MB for each by default, some 100,000 names.
- **Questions for many items are answered together**: those of one block unpack it once, the blocks are read in the file's order and, with `threads`, beside one another.
- **For a batch of pages** `dump.warm(ids)` reads what they will need before the first is rendered; the tables `wbc_entity_usage` tell it, as they do for a store. For a whole wiki the store stays the better way: it reads the dump once in its order.
- **Whole or not there**, checksums, and refusing another version, as the store does. The index also has the size and the last bytes of its file, and is refused beside another one.

**The interface**, in `dumps/wikidata`:

```scala
IndexedDump.make(from: Path, to: Path, merged: Option[DumpRun], threads: Int, told: Progress => Unit,
  blockSize: Int = IndexedDump.UsualBlock)
val dump = IndexedDump.open(file, IndexedDump.Settings(namesKept = 64 << 20, itemsKept = 64 << 20, threads = 4))
dump.of("trwiki"): EntitySource        // any wiki that the dump names
```

- `make` reads a dump packed with bzip2, with zstd or not at all, and packs and indexes in one pass. `ItemDump` reads zstd by this too, so the way through a pipe is no longer needed for a store.
- What the store tells of `Missing` and "not known" holds here in the same words: without Wikidata's tables an item that the dump lacks is not known, not missing.
- **A store before the dump:** `store.orElse(dump)`, an `EntitySource` that asks the second for what the first leaves out. So a page that has changed since loses nothing, at the store's speed.

**The library for zstd** is zstd-jni (BSD-2, 6.6 MB, native code for all common systems): it is the only one of the two that packs at level 9, and it unpacks twice as fast. It becomes a dependency of `mediawiki4s-dumps-wikidata` alone.

## What it needs

- **Time:** some 40 minutes on 6 threads, estimated from 120 MB/s a thread at level 9.
- **Room:** 112 GB. The disk has 20 GB free beside the bzip2 dump (105 GB) and the present copy (98 GB). So the bzip2 dump would have to go first; its text is in the present copy, checked by its checksum, and it can be downloaded again. The present copy could go once the new one is checked. Each is the owner's to decide.

## How it is checked

- The text of the new file has the checksum of the dump's.
- 1,000 random items, and every property, by the index and by a script without our code.
- The same questions to the store and to the indexed dump: every item of the store gives the same JSON, every title of the two wikis the same item.
- The 200 articles of the Ukrainian Wikipedia and 2,000 of the Crimean Tatar one: the same HTML as from the store; the time of a page, with a cold and a warm cache, alone and in a batch of 2,000 on 1 and 6 threads. If items take more than a tenth of a batch's time, names get a file of their own.
- Blocks of 256 KiB, 1 MiB and 4 MiB on a part of the dump: size and time for the README's table.
- A wiki that no store was made for: 200 pages of the Turkish Wikipedia.
- Damage: a cut file, a changed byte in each part of the index, an index beside another day's file.

## Left to the builder

The order of the parts in the index's files; how titles are sorted within the memory; the names of the settings.
