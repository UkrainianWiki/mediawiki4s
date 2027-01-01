# The parser in a browser

Date: 2027-01-01. Can `wikitext/core`, with what it needs of `model`, be JavaScript or WebAssembly through [Scala.js](https://www.scala-js.org/), for reading and changing pages in a browser? It was a trial outside the build; nothing in the modules is changed.

**Yes, and it reads exactly as on the JVM.** About 25 places in 12 files have to be written in another way, and no rule of the parser changes.

## What was checked

Scala 3.9.0, Scala.js 1.23.0 with its full optimisation and ECMAScript 2022, Node.js 26.15.1, Java 21, an Intel Core i7-8700K.

| | JVM | JavaScript | WebAssembly |
|---|---|---|---|
| MediaWiki's saved trees (4,897) that are the same | all | all | all |
| 225 articles of nine wikis read otherwise than on the JVM | | none | none |
| The 225 articles (4.4 million characters), all nodes, once warm | 0.17–0.18 s | 0.50 s | 0.45 s |
| The first time over them | 0.24 s | 0.52 s | 0.46 s |
| What a page loads | | 1.73 MB, 271 KB with gzip | 0.83 MB, 256 KB with gzip, and 4 KB of JavaScript |

- "Read otherwise" goes by all nodes with their places, the titles of calls, the targets of links, categories, tables with their rows and cells, lists, and the length of the page after a parameter is set in its first three calls, or the message with which that is refused.
- An article takes 2 ms on average, so speed is no obstacle in a browser. The JVM is about three times as fast.
- The suites of the two other parsers and our own specs were not run in JavaScript, and no browser was tried. WebAssembly needs Chrome 137, Firefox 134 or Safari 26, or a newer one ([Scala.js](https://www.scala-js.org/doc/project/webassembly.html)).

## What has to be written in another way

Scala.js has no class for these, and says so when it links:

| What | Where | Instead |
|---|---|---|
| `toLowerCase(Locale.ROOT)` and `toUpperCase(Locale.ROOT)` | 14 calls in 7 files | `toLowerCase()`, which has no locale in JavaScript, but takes the computer's on the JVM: so a function of our own for each platform |
| `String.indexOf` with an end (Java 21) | 7 calls in 3 files | a function of our own |
| `named-characters.tsv`, read as a resource | `Escapes` | the table as Scala source, made by the build |
| `TrieMap` | `Document` | a map for one thread |
| `(?i:…)` inside a pattern | `TermColons` | both cases of each letter |

What the parser does not reach was not linked and so not tried: the hash in a file's address (`MessageDigest`), composing a user's name (`Normalizer`), dates (`Instant`).

## What it would take to keep

- `model` and `wikitext/core` built for both platforms, with a folder for the few functions that differ, and two more artifacts to publish.
- In CI, the saved trees and the specs of `core` in Node.js as well.
- A face in JavaScript: what Scala.js exports by itself is not for programs in JavaScript. [`wikitext/java`](../../wikitext/java/README.md) shows what it could look like.

**What it is good for** is a program on a wiki's page that changes calls and nothing else. The [monument lists editor](../../apps/monument-lists/README.md) is one, with code of its own in TypeScript for that. Expanding templates and making HTML was no part of this trial: there the pages that a text calls come over the network, so the ports would have to answer later rather than at once, which needs a design first.
