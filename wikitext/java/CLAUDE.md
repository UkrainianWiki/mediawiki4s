# wikitext/java

`wikitextJava` (`wikitext/java`, `mediawiki4s-wikitext-java`, package `wikitext.java`): the parser of `wikitextCore` for Java and Kotlin, written in Java ([the design](../../docs/superpowers/specs/2026-12-30-wikitext-java-design.md)). **It decides nothing about wikitext:** each class holds the Scala one (`Page` a `Document`, `Template` a `TemplateCall`, a node its node) and gives its parts as Java's types when they are asked for. Decisions and gaps are in [DECISIONS.md](DECISIONS.md).

- **A new public member of the Scala classes** needs one here or a line with a reason in `src/test/resources/…/left-out.txt`: `FacesSpec` fails otherwise. A new case of `Node` needs a class in `Node.java`, a line in `Pieces.node` and one in the specs' `Faces`.
- **No type of Scala or of our other modules** in a public signature or in the Javadoc (`FacesSpec` looks at the signatures). Every public member has Javadoc, and `javac` and `javadoc` take no warning.
- **The package is called `java`.** In a Scala file of the package `…mediawiki4s.wikitext`, and after `import ….wikitext.*`, `java.util` means this one when the module is on the class path: `_root_.java.util` there. Files of `wikitext.java` itself are not affected.
- `null` for an argument is a `NullPointerException` with the argument's name (`requireNonNull(name, "name")`); the package is `@NullMarked`, by which Kotlin knows the types. JSpecify is in the configuration `compile-only` of the build, so the POM does not name it.
- A list that is made when it is asked for is kept in a field that is not `volatile`: two threads may make it twice, and either one is whole, since the lists cannot be changed.
- `SameAsScalaSpec` and `EditingSpec` compare both faces: the saved trees of `wikitextCore`, made-up pages, and the pages that its `EditSpec` and `SwallowedSpec` parse (their `parse` is `protected` for this).
- `smoke/java` builds a program in Java and one in Kotlin with Maven on the published jars ([CONTRIBUTING.md](../../CONTRIBUTING.md#ci)).
