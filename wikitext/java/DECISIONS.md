# The parser for Java: decisions and known gaps

How a text reads, and which changes are refused, is in [the parser's own list](../core/DECISIONS.md): this module adds nothing to it.

## Decisions

- **The package is `wikitext.javaapi`,** called as Scala's own [`scala.jdk.javaapi`](https://www.scala-lang.org/api/3.x/scala/jdk/javaapi.html), while the artifact is `mediawiki4s-wikitext-java`. It was `wikitext.java` at first, which broke Scala code that did not even use it: with that jar on the class path, a file with `import ua.org.wikimedia.mediawiki4s.wikitext.*` and `java.util.List` below it did not compile (`value util is not a member of ua.org.wikimedia.mediawiki4s.wikitext.java`), nor did one of the package `wikitext` itself. Tried on 2026-12-31 with Scala 3.9.0 and 2.13.16; with `javaapi` all the same files compile, and so do wildcard imports in Java 21 and Kotlin 2.4.21.
- **The nodes are final classes and no records.** A record shows all its components, so the Scala node in it would be public, and a pattern with all fields (`case Heading(var span, …)`) would break with each new one. `switch` works with the types of classes too.
- **`Category` is a final class for the same reason,** equal by the place of its link and printed without the page's text. `Span` is a record: it has no more to get.
- **`Node` is an abstract class that extends `Piece`,** no interface beside it as it was at first: `page.text(node)` takes any piece, and a variable of the type `Node` was none. A second `text(Node)` would have made `page.text(link)` ambiguous.
- **`Piece`, which nodes, parts and arguments extend, is public,** and only this module can extend it. While it was hidden, `List.of(call, link)` with `var` and Kotlin's `listOf(link, call).map { it.span() }` did not compile, and `span()` could not be called by reflection.
- **Tables, rows, cells, lists and items are `Piece`s:** `page.text(table)` works, and two are equal by place, where in Scala each is equal to itself alone: here they are made anew when they are asked for. `contains` refuses a node of another page, as `Page.text` does. A `TableRecord` is no `Map` but has one, `cells()`.
- **Parameters and rows are read into records only** (`Fields.to`), by the parser's own `FieldPlan`, so what a text is for each type is decided there. What Scala finds as `given`s is told by a `RecordReader`, which has the names too: there is no `FieldNames`. The record is known when a name is told, so one that is no component is refused at once, in Scala only when the names are used.
- **A row with a fault gives a `FieldsResult` and no exception,** since among thousands of rows some have one; `orElseThrow()` is for who wants one.
- **A `FieldReader` of a function** takes an `IllegalArgumentException` or a `DateTimeException` of it for its refusal, which is how Java's own `parse` and `valueOf` refuse. Any other exception is a fault and comes out. So does any exception of the record's own constructor, as in Scala: it is of no one field, and a `FieldError` has the name of one.
- **A `TableRecord` is equal by its cells, a `FieldError` by what it tells,** since both are made anew when they are asked for.
- **Nodes are equal by place:** of one kind, at one place of one page. So no depth takes stack in `equals`, `hashCode` and `toString`, and nodes of two pages with the same text differ, as an `Edit` of one is refused by the other. `toString` tells the kind and the place, never the text.
- **`Node.Argument` has a `span`,** from its name to the end of its value, which the Scala class lacks.
- **`Page.target` and `Page.text` refuse a link or a piece of another page** with an `IllegalArgumentException`. The Scala methods read whatever stands at that place of their own page, and so does `text(Span)`, since a place is of no page.
- **What a program can act on has an exception of its own, a mistake of the program has none** (2027-01-01): `EditRefusedException` with one of five reasons, each with another remedy, and `SiteInfoException`. Both are `IllegalArgumentException`s, as are a piece or a change of another page, a page read with `parseTranscluded` and a name that is no namespace's, which a program has no use to catch. The reasons are made by the Scala parser, which throws an exception of the same name; `EditingSpec` compares them.
- **`Wiki.ofSiteInfo` refuses an answer that lacks one of its eight sections** and names the `siprop` to ask for: without `functionhooks`, say, a function would silently be read as a template. `interwikimap` is read when it is there; `doubleunderscores` is not, since nothing here tells of switches. JSON deeper than 100 is refused. No message repeats more than 100 characters of the answer.
- **`Wiki.builder()` begins with MediaWiki's own namespaces** under their English names, which every wiki reads beside its own, so that a wiki with only its template namespace named still finds files and categories. `Wiki.english()` is that builder unchanged: the wiki's own namespace is `Project`, not `Wikipedia`, and there is no `Module`.
- **`Wiki.builder().caseSensitive()`** leaves the capital letter to the namespaces of special pages, accounts and messages, [as MediaWiki does](https://www.mediawiki.org/wiki/Manual:$wgCapitalLinks).
- **A kind of node that this module does not know** can only come from another version of `mediawiki4s-wikitext`, since `FacesSpec` compares the kinds. It is an `IllegalStateException` that names the two artifacts, and never passed off as text.
- **The tests of the public face are in Java, with JUnit** (decided on 2026-12-31): a test in Scala calls what a program in Java could not, and does not show where the face is awkward from Java. What compares with the Scala classes stays in ScalaTest. JUnit comes by [sbt-jupiter-interface](https://github.com/sbt/sbt-jupiter-interface), which sets its version (`JupiterKeys` in `build.sbt`), so the two are raised together; both are for tests only, and the configuration `test-only` keeps them out of the POM.

## Java 21, not 17

The module stays at Java 21 (decided on 2026-12-31). Java 17 would take seven replaced calls and a second version in CI. It can be added later without breaking anybody, so it waits until somebody asks.

Tried on 2026-12-31 with `-java-output-version 17`: Scala 3.9 itself allows it, our code does not.

- `model` calls `Math.ceilDiv` once (`FileRules`), which is [of Java 18](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/Math.html#ceilDiv(long,long)).
- `wikitextCore` calls `String.indexOf(what, from, until)` in six places of `LinkReader` and `Stretch`, which is [of Java 21](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/String.html#indexOf(int,int,int)). It is what keeps the search in a part of a long text from reading the rest of it, so a stand-in has to be as fast.
- This module's own code compiles for 17 but for a link in its Javadoc to `MatchException`.

With stand-ins for these calls all tests passed on a Java 17 machine, 594 of `wikitextCore` and 52 of this module, with those left out that are written for a newer Java (a `switch` with patterns) and with small additions for `HttpClient` and `ExecutorService`, which only later versions close by themselves. So Java 17 needs seven calls changed and a build of `model` and `wikitextCore` for 17, not a change of design.

## Known gaps

- **A record within a record** is not read, as in Scala, nor is a class that is no record: in Kotlin a data class needs `@JvmRecord`.
- **A component of a type with types of its own** (`List<String>`), `Optional` aside, is not read, where a Scala `given` can: a reader is told by its class, which does not have them. A reader for one component by its name could be added.
- **`markupUsed`** is left out: it is for our own counts. Everything left out is in `src/test/resources/…/left-out.txt` with its reason.
- **On the module path** only this jar works, with the others on the class path: the names of the jars with `_3` give no name of a module, and their manifests have none (`Automatic-Module-Name`). None is added for now (decided on 2026-12-31): such a name is a public promise.
- **Expanding and rendering** are not here: a module of their own is planned.
