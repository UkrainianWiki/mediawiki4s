# The wikitext modules for Java

Status: approved 2026-12-30; [the plan of the parser's module](../plans/2026-12-30-wikitext-java.md).

## Why

Most programs on the JVM that read wikitext are written in Java or Kotlin. Of the parsers that they can take today, Sweble is the one most used ([20 artifacts name its parser](https://mvnrepository.com/artifact/org.sweble.wikitext/swc-parser-lazy)); a [fork](https://github.com/rzo1/sweble-wikitext) keeps it building, with [4.0.1 of September 2025](https://mvnrepository.com/artifact/io.github.rzo1.org.sweble.wikitext/swc-parser-lazy). Ours reads templates and links as MediaWiki does, changes a page without touching the rest of it, and renders pages with their Lua modules. A Java programmer cannot use it comfortably now.

**Goals:** a Java programmer reads, changes and renders a page without seeing a Scala type, from the README's example alone. Kotlin gets the same.

**Not goals:** the client for the Action API, the dumps, the bots; Android; a second implementation.

**What would make it a failure:** two libraries that drift apart; a Java class that lacks what the Scala one can do and nobody notices.

## How it is today

A trial of 2026-12-30 used the jars as they are from Java 21. It compiles without a warning and works, and looks like this:

```java
TitleCodec$.MODULE$.apply(scala.collection.immutable.Vector$.MODULE$.empty(), TitleCodec$.MODULE$.apply$default$2(), …)
for (TemplateCall call : CollectionConverters.asJava(page.templates("Card")))
  OptionConverters.toJava(call.value("year")).orElse("none")
```

What stands in the way: Scala's collections and `Option`, default arguments, companion objects, and ids and titles that Java sees as `String` and `long`. What does not: nodes and calls are ordinary classes, `instanceof` with a pattern works, names are plain.

## Approaches

| | For | Against |
| --- | --- | --- |
| **1. A small module on top, in Java (chosen 2026-12-30)** | Java's own types and Javadoc; the Scala code stays as it is | a second face to keep in step |
| 2. Java's types in the Scala classes | one library | every class has two of each method; the Scala side gets worse |
| 3. Only the HTTP server | any language | a server to run; no parsing or editing |

It is written in Java rather than in Scala: a Scala source cannot make records or Javadoc, and the module then is its own first user from Java.

## What it looks like

```java
Wiki wiki = Wiki.wikimedia("uk", siteInfoJson);           // or Wiki.english(), without a file
Page page = wiki.parse("{{Card|name=Castle|year=1650}} text");

for (Template card : page.templates("Card")) {
  String year = card.value("year").orElse("none");
}
String changed = page.edited(page.templates("Card").stream()
    .map(card -> card.set("year", "1651"))
    .toList());
```

- `List`, `Map`, `Optional`, `Instant`; never `null`, neither taken nor given.
- Every class is immutable and may be used by many threads.
- The tree is a `sealed interface Node` with a record for each kind, so that `switch` tells when a kind is missing.
- An edit that is refused throws the exception that it throws in Scala, with the same words.
- Names of pages are `String`s that the library checks where they come in. Java has no types that cost nothing, and wrappers for each would make short programs long.

Rendering:

```java
Renderer renderer = Renderer.of(wiki, title -> Optional.ofNullable(texts.get(title)));
Rendered shown = renderer.render("Замок", text, Instant.now());
shown.html();
shown.problems();     // what was shown as it is written, and why
```

`PageStore`, the interface behind the lambda, has one method that must be written, the text of a page, and others with defaults: texts of many pages at once, which pages and files there are, data of Commons. A page live from a wiki is `Renderer.live("uk.wikipedia.org", userAgent)`.

## Modules

The package of the first is `ua.org.wikimedia.mediawiki4s.wikitext.javaapi`. The plan had `wikitext.java`, changed on 2026-12-31 because that name hides Java's own package from Scala code ([DECISIONS.md](../../../wikitext/java/DECISIONS.md)).

| Module | Has | Needs | Jars |
| --- | --- | --- | --- |
| `mediawiki4s-wikitext-java` | parsing, links, categories, edits | `mediawiki4s-wikitext` | ours below 1 MB, and Scala's library of 9.8 MB |
| `mediawiki4s-wikitext-render-java` | expansion, modules, HTML | the first, `-expand`, `-lua`, `-html` | about 5 MB more |

A live wiki needs the API client, sttp and upickle too. It is in the second module only if a trial shows that they add little; else in a third.

Published under the same group and version. The names have no `_3` at the end: they are Java artifacts, whatever they stand on. Java 21 is needed, as for the rest. Whether the parser alone runs on 17, which more programs have, is tried in the first task, since Scala 3.9 itself allows it.

## How the two stay in step

- A test lists the public methods of the Scala classes that the module covers and fails when one has no counterpart and is not on the list of those left out, with the reason.
- The examples of the README are compiled Java, as those of the other modules are compiled Scala.
- A specification in Java (JUnit is not needed: ScalaTest calls it) uses only the public face, and one test looks at every public signature for a type of Scala.
- MiMa guards the module as it does the others.
- `smoke/` gets a Java program built with Maven against the published jars: it shows that the POM is right for people without sbt.

## The licence

The project is GPL-3.0-or-later, so a program that is given to others together with our library has to be under a compatible licence. Sweble is under Apache-2.0. For many Java users this decides more than the methods do. This is a technical reading, not legal advice.

| Part | What it is made from | Could it be under Apache-2.0? |
| --- | --- | --- |
| `model`, `wikitext/core` (the parser and edits) | our code, by one contributor account; no file of MediaWiki's in it. It is written after what MediaWiki's preprocessor does, and `TreeReader` names its class | perhaps: see below |
| `wikitext/expand`, `html` | parts follow MediaWiki's PHP closely; its messages and tables are in the resources | no |
| `wikitext/lua` | Scribunto's Lua files, unchanged | no |
| `wikitext/math` to come | the extension's table | no |

Two things have to be settled before the first line of the table is true:

1. **Is the parser a work derived from MediaWiki's?** It does the same by other code: spans of the source in place of a tree of parts, one pass. But its authors read the PHP. A comparison of `TreeReader`, `LinkReader`, `Escapes` and `TitleCodec` with their counterparts, written down file by file, is the least that is needed; a lawyer's word is better. What is found too near is written anew or stays GPL.
2. **Where `named-characters.tsv` comes from** is not told in the repository. The names are those of the HTML standard and can be made from its own list.

Then it is the owner's decision. Both can hold: the parser under Apache-2.0, everything built on it under the GPL, which allows that. Contributions of others make a change harder later, so the question is best answered before the first release. **Nothing of the module's design depends on the answer**, and it is not held up by it.

## In what order

1. The parser's module: parsing, links, categories, edits; its tests of step-keeping; the program built with Maven.
2. The comparison for the licence, as a note in `docs/research/`; the owner decides.
3. Rendering.

Each is a pull request. They come after the small functions; rendering after the formulas, so that its interface is made once.

**Later, not in these three:** tables and lists as in Scala, and named fields: `call.to(Site.class)` reads a record class by its components, with the same `FieldReader`s as [in Scala](2026-12-30-wikitext-named-fields-design.md).

## Left to the builder

Names of the records of `Node`; whether `Page` keeps the Scala document or its own lists (the first, unless a measurement speaks against it); how the README is split between the two modules.
