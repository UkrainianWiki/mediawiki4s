# The Parser for Java Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a Java or Kotlin program reads and changes wikitext with the published jar, without seeing a Scala type.

**Architecture:** `mediawiki4s-wikitext-java`, written in Java, holds the Scala document and gives its parts as Java's own types when they are asked for. It decides nothing about wikitext. Tests compare its public face with the Scala one, so that neither moves alone.

**Tech Stack:** Java 21, ScalaTest for the tests, Maven only for the smoke program. No new library.

**Spec:** [the wikitext modules for Java](../specs/2026-12-30-wikitext-java-design.md), its first step. The licence's comparison (its second step) is task 6; rendering gets a plan of its own after the formulas.

**When:** on `main` once the small functions are merged; it can be built beside the formulas, whose files it does not touch. Two pull requests: tasks 1–5, and task 6 alone.

## Decided here, for the owner to look at

1. **The package is `ua.org.wikimedia.mediawiki4s.wikitext.java`** in the folder `wikitext/java`. Inside it Java's own package is still `java.…`, since a full name begins at the root. *Changed on 2026-12-31 to `ua.org.wikimedia.mediawiki4s.wikitext.javaapi`, folder, project and artifact as before: a trial showed that a package called `java` hides Java's own from Scala code with a wildcard import of `wikitext` or in that package ([DECISIONS.md](../../../wikitext/java/DECISIONS.md)).*
2. **A wiki is described in one of three ways:** `Wiki.english()`; `Wiki.ofSiteInfo(json)`, the answer of `action=query&meta=siteinfo&siprop=general|namespaces|namespacealiases|magicwords|functionhooks|variables|extensiontags|protocols`, saved by the caller; or `Wiki.builder()` with namespaces by hand. The module asks no wiki. It reads the JSON itself, in about 100 lines, so that it needs no JSON library.
3. **Nodes tell of new kinds by a new release**: `Node` is sealed, so a `switch` without `default` stops compiling when a kind is added. The Scala documentation asks for a last `case _`; the Javadoc asks for `default` in the same words. Records' fields may grow until HTML tags and tables are read, so the Javadoc says to use the methods and not the patterns with all fields.
4. **`==` of deep trees**: records compare level by level, and hostile pages nest tens of thousands of nodes. Records hold the Scala node and their children lazily, compare by the place in the document, and `Page.all()` walks without recursion.

## Global Constraints

- No type of `scala.*` and none of `mediawiki4s` outside this module in a public or protected signature, a thrown type or the Javadoc.
- `Optional` and unmodifiable `List`, `Map`; `null` as an argument is a `NullPointerException` that names it; `null` is never given.
- Same results, order and words of exceptions as the Scala classes.
- `javac -Xlint:all -Werror`; every public member has Javadoc; google-java-format is not added: the layout is that of the examples in the design, two blanks, 100 columns.
- The artifact is `mediawiki4s-wikitext-java`, without `_3` (`crossPaths := false`), version and licence as the others.
- Documents name no account and no contact but `example.org`; no text of a real page in the repository.

## The public face

```java
public final class Wiki {
  static Wiki english(); static Wiki ofSiteInfo(String json); static Builder builder();
  Page parse(String wikitext); Page parseTranscluded(String wikitext);
  Optional<String> redirect(String wikitext);
  Optional<String> title(String text);            // as the wiki writes it, empty when it is none
}
public final class Page {
  String source(); String text(Span span);
  List<Node> nodes(); Stream<Node> all();
  List<Template> templates(); List<Template> templates(String name);
  List<Node.Link> links(); String target(Node.Link link); List<Category> categories();
  String edited(Collection<Edit> edits); String edited(Edit... edits);
}
public final class Template {
  String name(); Optional<String> title(); boolean isFunction(); boolean isCallable(); Node.Call node();
  Optional<String> value(String name); Map<String, String> values();
  Edit set(String name, String value); Edit set(String name, String value, Swallowed swallowed);
  Edit remove(String name); Edit remove(String name, Swallowed swallowed);
}
public sealed interface Node { Span span(); /* Text, Comment, Ignored, Call, Parameter, Extension, Heading, Link */ }
public record Span(int start, int end) {}
public record Category(String name, Optional<String> sortKey, Node.Link link) {}
public enum Swallowed { REFUSE, DROP }
public final class Edit { /* opaque: made by a Template, used by its Page */ }
```

`markupUsed` is left out: it is for our own counts.

## Review Focus

- An edit of one page used on another, two edits of one parameter, a value with `|`, `null`, an empty name: the exception and its words as in Scala.
- A page of 2 MB with 50,000 nested braces: `all()`, `toString`, `hashCode` and `equals` without a stack overflow, and no slower than twice the Scala call.
- `ofSiteInfo` with what a wiki really answers (`formatversion` 1 and 2, warnings, an error, a cut text, namespaces without `canonical`, right-to-left names) and with JSON that is hostile: deep, a megabyte of digits, half a surrogate.
- A Kotlin program sees no platform type where the Javadoc says never `null`.
- A program with another version of Scala's library on its class path, or on the module path of Java 9: what it needs is written in the README.

---

### Task 1: The module and the wiki

**Files:**
- Create: project `wikitextJava` in `build.sbt`; `wikitext/java/src/main/java/…/{Wiki,Json,package-info}.java`; `WikiSpec.scala`, `WikiFromJavaSpec.java` with its caller

**Interfaces:**
- Produces: `Wiki` as above, `Wiki.Builder.namespace(int id, String name, String... aliases)`, `.caseSensitive()`, `.language(String)`, `.build()`

- [ ] Specs: titles by each of the three ways equal those of `TitleCodec`; the site information of five wikis as made-up JSON in both formats
- [ ] See them fail; write; the module compiles with `-Xlint:all -Werror`
- [ ] Try `-java-output-version 17` for `model`, `wikitextCore` and this module, and run their tests on Java 17 in a container: the answer, with what stands in the way, goes to `DECISIONS.md`; the setting changes only if nothing stands in the way
- [ ] Commit

### Task 2: Reading

**Files:**
- Create: `Page.java`, `Node.java`, `Span.java`, `Template.java`, `Category.java`
- Test: `PageSpec.scala`, `SameAsScalaSpec.scala`

**Interfaces:**
- Consumes: `Wiki` of task 1
- Produces: the reading methods of `Page` and `Template`, all of `Node`

- [ ] Specs: the saved trees of `wikitextCore` (its test files, about 4,900) read by both faces give the same nodes, spans, links, categories, calls and values
- [ ] See them fail; write; lists are made when first asked for
- [ ] The hostile page of the review focus; commit

### Task 3: Editing

**Files:**
- Create: `Edit.java`, `Swallowed.java`; the methods in `Template` and `Page`
- Test: `EditingSpec.scala`

- [ ] Specs: the edits of `wikitextCore`'s own specs through both faces give the same text or the same exception with the same words
- [ ] See them fail; write; commit

### Task 4: The two faces stay in step

**Files:**
- Create: `FacesSpec.scala`, `wikitext/java/src/test/resources/…/left-out.txt`

**Interfaces:**
- Produces: a list of pairs, Scala class and Java class, for `Document`, `TemplateCall`, `Node` and its cases, `Wikitext`, `CategoryLink`, `Swallowed`

- [ ] By reflection: each public method of the Scala classes has one of that name in Java, or a line in `left-out.txt` with a reason; a line whose method is gone fails too
- [ ] By reflection: every public signature is free of `scala.` and of our other packages
- [ ] Seen failing by a method added for the try; commit

### Task 5: Published, documented, tried from outside

**Files:**
- Create: `wikitext/java/{README,CLAUDE,DECISIONS}.md`, `examples/src/main/java/…`, `smoke/java/pom.xml` with one program in Java and one in Kotlin
- Modify: `README.md` (one more artifact, a Maven snippet), the root `CLAUDE.md` map, `docs/{compatibility,releasing}.md`, `DocSnippetsSpec` (Java blocks), `DocumentsSpec`, `.github/workflows/build.yml` (the `smoke` job), `build.sbt` (MiMa without `_3`, no TASTy-MiMa)

- [ ] `DocSnippetsSpec` finds each Java block of the README in compiled code
- [ ] `mvn -B verify` in `smoke/java` against the locally published jars, with an empty local repository but for them: the POM names `mediawiki4s-wikitext_3` and Scala's library and nothing more
- [ ] Javadoc is built and has no warning; the jar with it is what `publishLocal` makes
- [ ] All tests of the module, `wikitextCore`, `examples`; scalafmt, scalafix, `compatCheck`, private strings; independent review; pull request

### Task 6: The parser beside MediaWiki's code, for the licence

**Files:**
- Create: `docs/research/{date}-parser-origin.md`

- [ ] For each file of `model` and `wikitext/core`: what of MediaWiki it answers to (class and method at 1.47.1, with the address of the source), what is alike (names, order of steps, tables, comments) and what is not; one of three words for it: own, close, taken
- [ ] Data: where `named-characters.tsv`, the lists of `WikiSyntax` and the case rules come from, by the history of the repository and by comparing them with the HTML standard's list and MediaWiki's
- [ ] By `git log`: whose work the files are, told as a number of contributors, without names
- [ ] What would have to be written anew, and how much; the licences of what the two modules need at run time
- [ ] The note says plainly that it is no legal advice, and gives no verdict where one is needed; a pull request of its own; the owner decides
