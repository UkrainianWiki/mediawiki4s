# What readers see of Wikidata in Ukrainian Wikipedia's articles

Measured on 2026-12-29 for [the design of Wikidata support](../superpowers/specs/2026-12-29-wikitext-wikidata-design.md). The table of use in the wiki's dumps tells what templates ask for. This tells what of it is seen.

## How

- **200 articles** of Ukrainian Wikipedia, taken at random from an earlier sample, with their templates and modules, from the dump of 2026-12-01.
- **A local MediaWiki 1.47.1** with Wikibase, by `scripts/wikitext-truth.sh wikidata` and the harness of the experiment. It was given the 4,651 items and properties that the live wiki's table (`wbc_entity_usage`,
  [the dumps](https://dumps.wikimedia.org/ukwiki/), 2026-12-01) names for these articles, or that their statements name, as [Wikidata's API](https://www.wikidata.org/w/api.php) gave them on 2026-12-29, with labels in 9 languages. Nine properties of types that this wiki lacks
  (lexemes, formulas and the like) were left out.
- Each article was rendered with everything, without any item (the properties stayed), and once for each type of value with the values of that type left out. The words shown and the pictures were compared.
- **The control:** rendered twice with everything, all 200 pages were the same byte for byte.

**Is it right?** The live table has 32,107 rows of use for these articles, without those for a page's title and links to other wikis, which the live wiki writes for a page's own item in any case. The local wiki made 31,985 of them (99.6%).
Without regard to which property of an item was read, it is 28,075 of 28,126 (99.8%). The other way round the local wiki has 32,792 rows that the table lacks, nearly all of them single properties; without regard to the property, 147. The likely
reason is a limit of Wikibase (`entityUsageModifierLimits`): of an item whose statements a page reads by more than ten properties the table keeps one row for all.
One article lacks items that the live wiki used (4 of 510). A first run found much less: 43 of the texts were from an experiment that had cut calls out of them. With the whole texts the difference went away.

## What is seen

| Left out | Articles whose words change | Only a picture is missing | Only links or attributes | Words lost, all articles |
| --- | ---: | ---: | ---: | ---: |
| all items | 139 (69.5%) | 0 | 5 | 8,415 |
| all statements | 137 (68.5%) | 0 | 2 | 8,348 |
| external identifiers | 96 (48.0%) | 0 | 4 | 3,512 |
| other items | 87 (43.5%) | 0 | 0 | 3,518 |
| text | 69 (34.5%) | 0 | 3 | 415 |
| time | 46 (23.0%) | 6 | 0 | 785 |
| coordinates | 45 (22.5%) | 0 | 15 | 754 |
| text in a named language | 35 (17.5%) | 0 | 1 | 271 |
| addresses on the web | 19 (9.5%) | 0 | 7 | 144 |
| quantity | 18 (9.0%) | 0 | 0 | 561 |
| files of Commons | 8 (4.0%) | 46 | 0 | 21 |
| property | 0 | 0 | 0 | 0 |
| map shape | 0 | 0 | 0 | 0 |

With 200 articles a share near 70% is right to about 6 points, one near 5% to about 3; "0" means under about 1.5%.

**Our renderer as it is:** 156 of the 200 articles come to a module that needs `mw.wikibase`. Each of the 156 has the problem `NoLuaLibrary(mw.wikibase)`, and no article that uses Wikidata here goes without it: nothing is left out in silence.

**With the items read (step 2, the same day):** no article lacks `mw.wikibase` any more. On the same 200 articles, with the same items and MediaWiki's answers above:

| | Articles |
| --- | ---: |
| wait for `{{#property:…}}` in a template | 136 |
| wait for a function of Lua that writes a value as text | 2 |
| have no problem of Wikidata | 62 |

- All 62 took from each item exactly what MediaWiki took. 24 of them have no problem at all, and the same words.
- Of the other 138, one took more than the local wiki, which had not linked that article to its item. The live wiki's table has the item, as we do.
- So of step 3 `{{#property:…}}` is the most urgent by far.
- **The time**, one page after another on one thread of a warm JVM (Intel Core i7-8700K, Java 21): the median page takes 66 ms with the items and 49 ms without, the mean 93 and 61 ms, the slowest 0.67 and 0.64 s. The 4,664 entities as JSON take
  about 260 MB of memory.

**With values written as text and with links (step 3, the same day):** no article waits for Wikidata any more. On the same 200 articles:

| | Articles |
| --- | ---: |
| have no problem at all | 64 |
| have another problem: links to special pages (over 97, nearly all the edit link of a navigation box), maps (58), pages of other wikis (10), `{{DISPLAYTITLE:}}` as a function (8), image maps (5), timelines (5) and others | 136 |

- 63 of the 64 have the same words as MediaWiki's answers above and took the same from each item. The other is the article that the local wiki had not linked to its item.
- Of the 136, 134 took the same from each item, and in the other two a whole template waits for a page of another wiki, so what it takes from the item is missing.
- **The time**, measured as in step 2: the median page takes 94 ms, the mean 117 ms, the slowest 0.70 s.

**With links to special pages, addresses of other wikis and titles with markup (the same day):** the same 200 articles, against a local wiki made anew, which gave the same answers as the first to the byte. This time its links to special pages were kept, and
compared by address, tooltip and class.

| | Before | After |
| --- | ---: | ---: |
| articles without a problem | 64 | 133 |

- **All 229 links to special pages**, in 124 of the 200 articles, are MediaWiki's.
- 128 of the 133 have MediaWiki's words. The other five are gaps of the comparison: in two articles a module calls `#coordinates`, which the list of functions given to us did not have; two showed the number of an item whose names the local wiki had lost
  while it was filled, and are the same once the names are there; the last is the article that the local wiki had not linked to its item.
- The other 67 have maps (58), image maps (5), timelines (5), and three have a number or a message that only a wiki knows.
- **On a wiki that tells `#coordinates` the figure is 131**: 57 articles wait for it, 53 of them with a map too. It is the next thing to do together with maps.
- With the 281 names of special pages of Ukrainian Wikipedia itself, in place of the local wiki's 161, the figure is 133 as well.

**With maps, coordinates and page indicators (the same day):** the same 200 articles, against a local wiki that has Kartographer and GeoData too, both of the branch REL1_47. Links to special pages, maps and indicators were no longer left out on either side.

| | Without a problem |
| --- | ---: |
| before, on a wiki that has `#coordinates` | 131 |
| with maps | 136 |
| **with coordinates and indicators** | **187** |

- **183 of the 187 are MediaWiki's page to the byte**: the HTML, the indicators (45 articles have one), the coordinates (51 have some) and what is taken of which item. The other four differ by the number in the class of an
  error of Lua alone, a known gap.
- **The other 13** have an image map (5), a timeline (5), the size of a page or a revision, which only the wiki knows (2), and a list of the order of Wikidata's properties that was not among the given messages (1). Their coordinates and
  indicators are MediaWiki's too but in one, whose infobox waits for `{{PAGESIZE:}}`.
- **Against Ukrainian Wikipedia itself** (`prop=coordinates`, 4 requests): of the 191 articles not edited since 2026-12-01, 190 have the same places, 53 of them at least one. The other is the one with `{{PAGESIZE:}}`. The 9 edited since are the same as well. The wiki does not keep a
  place that is the primary one's again, as most infoboxes of settlements give it: 72 in these articles, which we have and which were left out here.
- **The longest monument list** (282,000 characters, 984,000 of HTML) takes as long as before: the medians of three warm runs in turn are 0.73, 0.95 and 1.09 s, before 0.70, 0.88 and 1.27 s, with other work on the computer.

**Over the live wiki, with the items asked of Wikidata's API (step 4, the same day):** the first 30 of the 200 articles, by our server (`wikitext-server`) and by uk.wikipedia.org itself, one after another with a second between them. The server made all 30 twice, with six minutes between: at first with nothing kept, then with the items forgotten (they are kept for 5 minutes) and the properties not (a day). Each article was also asked for again at once.

| | Median | Slowest or most | All 30 |
| --- | ---: | ---: | ---: |
| With nothing kept | 4.0 s | 20.5 s | 164 s |
| – requests to Wikidata | 2 | 29 | 123 |
| – requests to the wiki | 7 | 29 | 266 |
| With the properties kept | 3.5 s | 12.9 s | 117 s |
| – requests to Wikidata | 1 | 14 | 60 |
| – requests to the wiki | 7 | 29 | 257 |
| Again at once (one request to the wiki, none to Wikidata) | 0.3–0.4 s | 1.4 s | |
| The wiki's own answer | 0.6 s | 1.3 s | |

- **No article lacks anything of Wikidata**: none has the problem `ItemNotKnown`. In 19 articles no template or tag stayed as written, and 18 of them have the same words and the same links to other sites as the wiki's answer; the 19th lacks a video. In the other 11 a template or a tag waits for something else (`{{DISPLAYTITLE:}}` as a function, coordinates, image maps), and what it would take from Wikidata was not compared.
- **With nothing kept 25 of the 30 need at most 5 requests to Wikidata**, the other five 6, 9, 11, 17 and 29. The one with 29 uses 302 entities. Modules read properties one after another, and the wiki does not name all of them in what the page uses: 65 of the 123 requests were for properties alone, 11 more for properties and items.
- **With the properties kept 28 of the 30 need at most 3**, the other two 6 and 14, and 2 of the 60 requests are for properties alone.
- Before the properties of a page were asked for together, the 30 articles took 160 requests with nothing kept.
- After both rounds the server held 122 MB in all (after a full collection of its memory). The rooms for whole items and whole properties, 64 MB each, were not filled by 30 articles.
- The times are of one run over a home connection, with other work on the computer, and most of a first answer is waiting for the two wikis. The first article's includes the wiki's settings.

**From a store of the dump (step 5, the same day), tried on a part of the dump only:** the dump of 2026-12-21 (104.6 GB) was still being downloaded. One store was made for the Ukrainian and the Crimean Tatar Wikipedia (tables of 2026-12-01, names in six languages) from its first 23.95 GB, 26,394,891 entities. The computer (i7-8700K, 12 threads) did other work all the time, so the times are higher than on a quiet one.

| Making the store | |
| --- | ---: |
| entities that the two wikis' tables name | 68,793 and 2,677,763 |
| entities kept, all properties found so far among them | 644,220 |
| entities that the tables name and this part of the dump lacks | 2,049,457 |
| size | 2.55 GB (72 MB of it the index) |
| time, 7 threads | 71 minutes |
| – of it the wikis' tables and Wikidata's 5,012,282 merged entities | 97 s |
| largest memory of the process | 3.4 GB |

- **The entities are the dump's to the byte**: 200 random ones, of the first 1 GB of the dump, compared by our reader and by a script without any of our code.
- **At this pace the whole dump takes some 5 hours**, not the under 3 of the plan. With 8 threads and nothing kept, the first 1 GB was read at 9.4 MB/s, which would be some 3 hours. Neither was tried on the whole.
- **The 200 articles**, with the part's entities (575 of those that they use, 123 of them properties) in place of the saved ones, and the saved ones for what the part lacks:
    - 199 have the same HTML as with the saved items, all 200 the same problems. The one that differs shows two children of a person: the item got two more statements between the dump and the day it was saved.
    - One more article is recorded as using an item's pages on other wikis: the saved item had been asked for without them, the dump has them.
    - 133 have no problem, as before, and 129 of them MediaWiki's words. Of the other four one is the article with the changed item, two show the function `#coordinates`, which this run was not told of, and one is the article that the local wiki had not linked to its item.
- **The time**: reading from the store, with unpacking, took 3.0–3.5% of a page's time, parsing the whole items and properties (measured by parsing the same texts again) 8–11%. Properties alone, read and parsed, took 3.5–5.1% in eight runs over the 200 warm articles; reading them, the only part that a store could save by keeping them, 0.8–1.0%.
- **2,000 random articles of the Crimean Tatar Wikipedia by the store alone**, without a request for a page or an item: the part knows the item of 454 of them.
    - Of these 454, 446 lack nothing of Wikidata, and 8 lack a property that the part does not have.
    - Of the other 1,546, 1,340 say that their own item is not known, 9 that a property and 3 that another item is not. In 194 nothing of Wikidata is asked for in vain.
    - 524 of the 2,000 wait for the rules of the Crimean Tatar language, which the renderer does not have.
    - The median page takes 42 ms, the slowest 3.7 s.

**From a store of the whole dump, on 2026-12-31**, for the same two wikis, by the classes of that time. The dump had been packed anew with zstd, level 9 (97.8 GB), as a program for bzip2 needs some nine hours of one core
to unpack it. `zstd -dc` unpacked it into a pipe, which `ItemDump` reads as a dump that is not packed. There was some other work on the computer again.

| Making the store | |
| --- | ---: |
| entities of the dump, read to its end | 122,907,078 |
| entities kept, all properties among them | 2,706,320 |
| entities that the tables name, and that neither the dump has nor the tables tell as merged | 544 |
| size | 10.27 GB (118 MB of it the index) |
| time, 6 threads | 26 minutes, 97 s of it the wikis' tables and the merged entities |
| largest memory of the process | 1.8 GB |

- **So the time was that of bzip2.** The part of the dump above took 71 minutes; the whole, five times as long, took 26.
- **The entities are the dump's to the byte**: 200 random ones of the whole store, compared by our reader.
- **The 200 articles by the store alone**, without a saved item: 132 have no problem, 129 of them with MediaWiki's words. One less than above has none, since an item that it uses is not in the store. The three others are
  among the four above: the two with `#coordinates` and the one that is not linked to its item.
- **2,000 random articles of the Crimean Tatar Wikipedia**: none lacks anything of Wikidata. The own item of 1,991 is known, 9 have none. The median page takes 18 ms, the slowest 1.2 s.

**From a dump with an index, tried on a part of it, on 2026-12-31** ([the design](../superpowers/specs/2026-12-31-wikidata-dump-index-design.md)). The first 75 frames of the copy packed with zstd (1.57 GB, 20.1 GB
of text, 1,521,530 entities) were packed anew by `IndexedDump` in blocks of three sizes, on 3 threads. The computer had two to three times as much other work as it has threads, and
not always the same, so the time of a clock says little here. The time of the processor, which is that of the whole process, says more.

| Blocks of | 256 KiB | 1 MiB | 4 MiB |
| --- | ---: | ---: | ---: |
| the packed part, GB | 2.01 | 1.75 | 1.63 |
| the whole dump by that, GB | 125 | 109 | 101 |
| processor's time to make it | 341 s | 362 s | 337 s |
| time to make it, by the clock | 135 s | 278 s, 456 s | 160 s |
| an item alone, not in memory: processor's time | 0.6 ms | 1.4 ms | 4.3 ms |
| the same by the clock, median: from the disk, from the system's cache | 0.55, 0.31 ms | 1.5–2.2, 0.9–1.1 ms | 4.7, 4.2 ms |
| 125 random items together: processor's time | 58 ms | 150 ms | 481 ms |
| `warm` of 8,000 random items: processor's time | 0.96 ms an item | 1.5 ms | 2.6 ms |
| the same by the clock, 1 thread, 6 threads | 6.6 s, 1.6 s | 23–27 s, 12–15 s | 44 s, 28 s |

- **The whole dump takes some 9 hours of one core to pack**, by this part. The size of a block makes no difference to that.
- **Six threads read four times as fast as one** with blocks of 256 KiB. With the others at most twice as fast, but then the computer had no more free cores: these are to be measured again on a quiet one.
- The index of this part has 153 MB, 93 MB of it titles. The process that packed took 1.0 to 1.4 GB.
- **The index alone was made again** from the packed part (blocks of 1 MiB, in the system's cache) in 13.6 s on 3 threads and 29.7 s on one, 44 s and 38 s of the processor, with at most 1 GB of heap; it was the same to the byte. By
  that the whole dump takes some 20 to 25 minutes on 3 threads, if the disk reads 85 MB a second. Packing the part took 76 s on 3 threads this time, 263 s of the processor, so some 2 hours for the whole.

**The same HTML**: 200 articles of the Ukrainian Wikipedia and 2,000 random ones of the Crimean Tatar one were rendered by the store alone, by the store before the part, and by the part before the store. All have the same HTML, the
same problems and the same record of what they use.

**What the items take of a page's time** was measured with a dump that answers all: the 4,961 entities that these pages ask for and the part lacks were put in among the others, one after every 150 lines, so that nearly each is in a block of
its own, as in the whole dump. Blocks of 1 MiB, 3 threads that render, each question unpacked by one:

| Share of the time of all pages | nothing kept | the usual memory | read beforehand by `warm` |
| --- | ---: | ---: | ---: |
| 20 Ukrainian articles, the first of a run | 28% | 17% | 2% |
| 280 more | 48% | 5% | 3% |
| 200 more | 42% | 5% | 3% |
| 2,000 Crimean Tatar articles | 21% | 7% | 5% |

- **So names need no file of their own**: for a batch of pages the items take under a tenth of the time. All 500 Ukrainian articles together, from an empty memory, take 7% for them.
- `warm` read the 2,847 entities of these 500 articles in 8.3 s on one thread, which is 3% of the time that the articles take.
- **With nothing kept, items take 28 to 48% of the Ukrainian articles' time**: the renderer asks for the names one after another, and each unpacks a block. So many pages should share one open dump, and a store before it helps: its names are read without unpacking a block.

**From the whole dump with an index, on 2026-12-31.** `IndexedDump.make` packed the copy of the dump of 2026-12-21 (97.8 GB with zstd, 1,858 GB of text) in blocks of 1 MiB, on 3 threads with `-Xmx4g`. The computer
had other work, up to several times as much as it has threads.

| Packing the whole dump | |
| --- | ---: |
| entities | 122,907,078, as in the store |
| blocks, wikis | 1,741,347, 960 |
| the packed dump | 105.4 GB, not the 109 of the estimate |
| the index | 1.87 GB: 0.57 GB places of entities, 1.22 GB titles |
| time | 1 h 54 min; 5.5 hours of one core |
| largest memory of the process, of the heap after a collection | 3.3 GB, 1.0 GB |
| an item alone: processor's time | 1.2 ms |
| the same by the clock, median, one thread: from the disk, from the system's cache | 1.4, 0.7 ms |
| 125 random items together: processor's time | 126 ms |
| the same by the clock, median: one thread, 6 threads, from the disk | 166 ms, 68 ms |
| `warm` of 8,000 random items by the clock, 1 thread, 6 threads | 11.6 s, 4.7 s |

- **The index alone was made again** in 10 minutes on 3 threads with `-Xmx2g` (2.2 GB for the process), half an hour of one core. All its files were the same to the byte but the head, which told blocks of 982 bytes: that is one short item
  between two that are longer than a block, which the finding of the size took for a full block. Nothing is read by that number; it is mended, with a test.
- **The text is the dump's to the byte**: `zstd -dc` of both files gave the same.
- **1,000 random entities** from 100 places, picked from the older copy by a script without our code, are the same, and so are the items of 207 pages of them on any wiki.
- **Every entity of the store** (2,706,320) has the same JSON in the dump, and each of the 1,965,499 pages on the store's two wikis leads to the same item in both.
- **The Turkish Wikipedia, for which no store was made**: 200 random articles were rendered from the wiki's dump of 2026-12-01 and the packed dump alone. None lacks anything of Wikidata; the dump gave all 243 entities that were asked for. 136 have no
  problem; of the rest 48 wait for names of languages, 14 for messages of the wiki. The first time items took 1% of the articles' time, parsing them 1.4%.
- **The items of 20,196 random Turkish articles** are those that the wiki's own table `page_props` names, but for 17: 5 have an item only in the dump, 7 only in the table, 5 another. The table is 20 days older; these were not looked at one by one.

**The links between items, on 2026-12-31** ([the design](../superpowers/specs/2026-12-31-wikidata-facts-design.md)). `ItemLinks.make` read the packed dump on 3 threads with `-Xmx4g`, and wrote to another disk.

| The links of the whole dump | |
| --- | ---: |
| links of the best rank, others | 886,831,301, 974,450 |
| properties, wikis | 1,718, 960 |
| left out: deprecated, unknown, no value, values that are other entities | 3,564,319, 567,564, 128,804, 59,323 |
| size | 2.10 GB |
| time | 31 min; 1.4 hours of one core |
| largest memory of the process, of the heap after a collection | 2.4 GB, 0.9 GB |
| reading all of P31, of P279, on one thread | 2.2–2.6 s, 0.1 s |
| reading the items of the Ukrainian and of the English Wikipedia | 0.1 s, 0.3 s |

| Property | best links | others | MB |
| --- | ---: | ---: | ---: |
| P2860 (cites work) | 314,932,175 | 41 | 1,143 |
| P31 (instance of) | 126,322,007 | 58,277 | 78 |
| P1433 (published in) | 47,239,822 | 3,015 | 85 |
| P407 (language of work or name) | 38,502,098 | 13,741 | 16 |
| P50 (author) | 36,353,395 | 464 | 109 |
| P921 (main subject) | 35,731,806 | 8,213 | 100 |
| P17 (country) | 20,906,591 | 308,169 | 14 |
| P106 (occupation) | 15,345,324 | 15,995 | 28 |
| P131 (located in) | 15,273,355 | 211,900 | 29 |
| P21 (sex or gender) | 11,549,850 | 330 | 7 |

- **Against a script without our code**, which parses each line as JSON: the 90,610 items at ten places of the dump have the same 796,405 links and pages in the folder. A folder of these items alone has the same
  counts of what is left out too.
- The design expected 1.1 thousand million links and 3.5 GB, by 7,938 items.

**The dates beside the links, on 2027-01-01** ([the design](../superpowers/specs/2026-12-31-wikidata-dates-design.md)). First 20 places spread evenly over the packed dump of 2026-12-21, 214,715 items:

- **Against a script without our code**: the same 147,462 dates, each with its precision, calendar, rank and whether its circumstances are told, and the same counts of what is left out: 42 deprecated, 137 "unknown value", 47 "no value".
- **The links stay as they are**: 1,201 files of links and pages are the same to the byte as those that the code before the dates makes.
- **Size**: 340 KB for these dates, 2.3 bytes each, in many small files. Made-up dates in the numbers of the whole dump took 2.6.
- **Speed of the walk over a line**, one thread, in turns on a computer with other work: 543 to 684 MB/s with the dates, 607 to 670 without, so no difference could be told.

Then the whole dump, on 3 threads with `-Xmx4g`, from and to the same disk, on a computer with other work:

| The whole dump with dates | |
| --- | ---: |
| dates of the best rank, others | 76,056,629, 623,669 |
| properties with dates | 69 |
| left out: deprecated, unknown, no value, other calendars, unreadable | 47,632, 111,527, 5,555, 24, 0 |
| size of the dates, of the folder | 122 MB, 2.22 GB |
| time | 32 min; 1.5 hours of one core |
| largest memory of the process | 2.7 GB |
| reading the deaths (P570) of 1956, the vague ones | 5–84 ms, 0.3–0.4 s |

- **The links stay as they are**: all 2,678 files of links and pages are the same to the byte as those of the folder made before the dates.
- **Dates take 1.6 bytes each**, where the design reckoned 2.6 with made-up ones: 54 million are days of publication (P577), 1.2 bytes each, as many items have the same ones.
- **Against the query service**, asked on 2027-01-01 for the humans that died in 1956 (the best dates, no coarser than a year): it has 16,077, the folder 16,002, and 15,979 are in both. 98 are only there, 23 only here, and 7 have another precision or calendar.
  Each of these 128 was looked up in the history of its item: the folder has what the item said on 2026-12-21, and its dates or its kind were changed since; 91 were made after that day.

## What follows

- **Step 2 needs statements first of all.** Without the statements nearly the same articles change as without any item. Labels and links of items matter mostly through statements whose value is an item.
- **The nine types of the design come together** in step 3: each shows in at least 4% of the articles, and files of Commons in 27% with the pictures.
- **External identifiers are not a detail.** They change the most articles, by the lists of catalogues below an article.
- **Values that are a property, and map shapes, go to the end of step 3**, by the plan's rule (under 1% of the pages). Tables, formulas and lexemes were not tried: the dumps' table has them in under 0.5% of articles.

## Limits

- One wiki and 200 articles. Crimean Tatar Wikipedia takes statements more often (87% of its articles).
- The items are four weeks newer than the articles.
- Whether files exist was made up, and `{{#coordinates:}}` showed nothing. The extensions for maps and for Commons' tables were not there, so what they show of Wikidata is not counted.
- "Without a type" leaves out the values, while labels and the properties' own types stay.
