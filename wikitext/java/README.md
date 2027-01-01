# mediawiki4s-wikitext-java

The [parser of `mediawiki4s-wikitext`](../core/README.md) for programs in Java and Kotlin: it finds the template calls, links and categories of a wikitext as MediaWiki reads them, and changes the parameters of a call without touching the rest of the text. Its classes are in the package `ua.org.wikimedia.mediawiki4s.wikitext.javaapi`, and no type of Scala is seen.

## In a build

It needs Java 21 or newer. The name of the artifact has no `_3`. With Gradle:

```gradle
implementation("ua.org.wikimedia:mediawiki4s-wikitext-java:{version}")
```

With Maven:

```xml
<dependency>
  <groupId>ua.org.wikimedia</groupId>
  <artifactId>mediawiki4s-wikitext-java</artifactId>
  <version>{version}</version>
</dependency>
```

With it come `mediawiki4s-wikitext_3` and `mediawiki4s-model_3`, about 1.2 MB, and Scala's library, 9.4 MB. The licence is that of the project, GPL-3.0-or-later.

- **Another version of Scala's library.** The program needs `scala-library` 3.9.0 or a newer 3.x. When another dependency brings an older one, such as 2.13, Maven may choose that (Gradle takes the newest), and the program ends with a `NoClassDefFoundError` for a class of `scala.`: name `org.scala-lang:scala-library:3.9.0` among your own dependencies.
- **Java's modules.** A program without a `module-info.java` has nothing to do. One with it writes `requires mediawiki4s.wikitext.java;` and has this one jar on the module path and the others on the class path: a jar whose name ends in `_3` can be no module, and Java stops with `Invalid module name`.

## Reading and changing a page

```java
Wiki wiki = Wiki.english();
Page page = wiki.parse("{{Card|name=Castle|year=1650}} {{card|name=Tower}} [[Category:Forts]]");

for (Template card : page.templates("Card")) {
  String year = card.value("year").orElse("none");
  System.out.println(card.value("name").orElse("") + ": " + year); // Castle: 1650, Tower: none
}
for (Category category : page.categories()) {
  System.out.println(category.name()); // Forts
}

List<Edit> edits =
    page.templates("Card").stream()
        .filter(card -> card.value("year").isEmpty())
        .map(card -> card.set("year", "1700"))
        .toList();
System.out.println(page.edited(edits));
// {{Card|name=Castle|year=1650}} {{card|name=Tower|year=1700}} [[Category:Forts]]
```

A page never changes: `edited` gives a new text. To change that one too, parse it and find the calls anew, since an `Edit` of another page is refused, also when the text is the same. A change after which the text would read otherwise than asked, such as a value with a `|` outside links and calls, is refused with an `EditRefusedException`, whose `reason()` tells what can be done about it: another value (`VALUE`), one change after another (`OVERLAP`), or a plainer value and else a person who looks at the page (`PAGE`). So is one that would take away other calls of the same template, which a tag that is not closed can make a part of the value, unless you ask for it with `Swallowed.DROP`. The rules are those of [the parser](../core/README.md).

`edited` takes many changes at once, but none that overlap. Removing two parameters without a name is met most: without the first, the others are written with their numbers, so the two changes meet. Make such changes one after another, each on the text that the last one gave:

```java
String text = "{{Card|Castle|1650|stone}}";
for (String name : List.of("1", "2")) {
  Page page = wiki.parse(text);
  text = page.edited(page.templates("Card").get(0).remove(name));
}
return text; // {{Card|3=stone}}
```

## Tables and lists

`tables()` gives the tables that the page writes as `{| … |}` or as `<table>` (`isHtml()`), and `lists()` the lists of lines with `*`, `#`, `:` and `;`, both as MediaWiki cuts them. A cell's or an item's `text()` is its wikitext, and `words()` what a reader sees of it:

```java
Page results =
    wiki.parse(
        """
        {| class="wikitable"
        ! Name !! Place !! Photos
        |-
        | [[User:ExampleUser|Example]] || rowspan="2" | 1 || 12
        |-
        | Another || 7
        |}""");
Table table = results.tables().get(0);
for (TableRecord row : table.records().orElse(List.of())) {
  String name = row.cell("Name").map(TableCell::words).orElse("");
  System.out.println(name + ": " + row.cell("Place").map(TableCell::words).orElse("none"));
  // Example: 1, Another: 1
}
System.out.println(table.rows().get(1).cells().get(0).text()); // [[User:ExampleUser|Example]]

Page cities = wiki.parse("* [[Kyiv]]\n** [[Podil]]\n* [[Lviv]]");
for (ListItem item : cities.lists().get(0).items()) {
  System.out.println(item.words() + ", under it " + item.lists().size()); // Kyiv 1, Lviv 0
}
```

`records()` has the rows by the words of their headings, `column` one column and `grid()` a merged cell in every place that it covers. Where the page does not tell the columns apart, the first two are empty and `grid().lack()` may tell why. **Look at `loose()` before you count the rows:** a call may make rows, and only the wiki knows them. Lists in HTML are not read. All this is as in Scala, and told at more length [there](../core/README.md).

## Parameters and rows as records

`to` reads the parameters of a call, or a row that `records()` gives, into a record of your own. `RecordReader` has what the wiki calls the components, and the readers of types:

```java
record Site(int id, String name, Optional<BigDecimal> area) {}

static final RecordReader<Site> SITE =
    RecordReader.of(Site.class)
        .named("id", "ID")
        .reading(BigDecimal.class, FieldReader.decimal(',')); // this wiki writes 12,5
```

```java
Page sites = wiki.parse("{{Row|ID=101|name=Old mill|area=12,5}} {{Row|ID=new|area=3}}");
for (Template row : sites.templates("Row")) {
  FieldsResult<Site> read = row.to(SITE);
  read.value().ifPresent(System.out::println);
  // Site[id=101, name=Old mill, area=Optional[12.5]]
  read.errors().forEach(error -> System.out.println(error.message()));
  // ID: not a whole number: new
  // name: no such parameter
}
```

- **Types:** `String`, `int`, `long`, `BigDecimal`, `TableCell`, and an `Optional` of any. For others make a reader of a function: `.reading(Year.class, FieldReader.text().map(Year::parse))`. A type with types of its own, such as `List<String>`, cannot be read. In Kotlin a data class needs `@JvmRecord`.
- **Checks:** what the record's own constructor throws comes out of `to` and ends your loop. Check a value in the function of its reader, so that it is one of the errors.
- **An absent, empty or blank parameter** is an empty `Optional`, and an error for any other type. All the errors of a call are told at once; `orElseThrow()` makes them an exception.
- **`over`** puts what the page tells over a record that you have, for the components that `named` names, and `others` gives the parameters that it does not name.
- **`unseen`** tells the names that no row has, such as a mistyped one, which an `Optional` would hide.

Which texts are numbers, and which cells are an error, is told [there](../core/README.md#parameters-and-rows-as-values-of-your-own).

## Parameters and rows as records

`to` reads the parameters of a call, or a row that `records()` gives, into a record of your own. `RecordReader` has what the wiki calls the components, and the readers of types:

```java
record Site(int id, String name, Optional<BigDecimal> area) {}

static final RecordReader<Site> SITE =
    RecordReader.of(Site.class)
        .named("id", "ID")
        .reading(BigDecimal.class, FieldReader.decimal(',')); // this wiki writes 12,5
```

```java
Page sites = wiki.parse("{{Row|ID=101|name=Old mill|area=12,5}} {{Row|ID=new|area=3}}");
for (Template row : sites.templates("Row")) {
  FieldsResult<Site> read = row.to(SITE);
  read.value().ifPresent(System.out::println);
  // Site[id=101, name=Old mill, area=Optional[12.5]]
  read.errors().forEach(error -> System.out.println(error.message()));
  // ID: not a whole number: new
  // name: no such parameter
}
```

- **Types:** `String`, `int`, `long`, `BigDecimal`, `TableCell`, and an `Optional` of any. For others make a reader of a function: `.reading(Year.class, FieldReader.text().map(Year::parse))`. A type with types of its own, such as `List<String>`, cannot be read. In Kotlin a data class needs `@JvmRecord`.
- **Checks:** what the record's own constructor throws comes out of `to` and ends your loop. Check a value in the function of its reader, so that it is one of the errors.
- **An absent, empty or blank parameter** is an empty `Optional`, and an error for any other type. All the errors of a call are told at once; `orElseThrow()` makes them an exception.
- **`over`** puts what the page tells over a record that you have, for the components that `named` names, and `others` gives the parameters that it does not name.
- **`unseen`** tells the names that no row has, such as a mistyped one, which an `Optional` would hide.

Which texts are numbers, and which cells are an error, is told [there](../core/README.md#parameters-and-rows-as-values-of-your-own).

## What a wiki decides

Wikis differ in the names of their namespaces and in the words of their functions. `Wiki.english()` knows MediaWiki's own. For any other wiki save, once, what it says of itself, and give that to `Wiki.ofSiteInfo`, which asks no wiki:

```bash
curl -o uk.wikipedia.org.json 'https://uk.wikipedia.org/w/api.php?action=query&meta=siteinfo&siprop=general|namespaces|namespacealiases|magicwords|functionhooks|variables|extensiontags|protocols&format=json&formatversion=2'
```

Or name the namespaces by hand; the functions are known by their English words then:

```java
Wiki saved = Wiki.ofSiteInfo(Files.readString(Path.of("uk.wikipedia.org.json")));
Wiki byHand =
    Wiki.builder()
        .language("uk")
        .namespace(10, "Шаблон", "Ш")
        .namespace(828, "Модуль", "Module")
        .build();
System.out.println(byHand.title("ш:приклад")); // Optional[Шаблон:Приклад]
System.out.println(saved.title("a[b")); // Optional.empty
```

## The nodes

`nodes()` gives what a page is made of, and `all()` the nodes of every depth. Each knows its place in the source. New kinds will come, so give a `switch` its `default`:

```java
page.all()
    .forEach(
        node -> {
          switch (node) {
            case Node.Heading heading -> shown.append(page.text(heading)).append('\n');
            case Node.Link link -> shown.append("  ").append(page.target(link)).append('\n');
            default -> {}
          }
        });
```

`Wiki` and `Page` may be used by many threads at once. Nothing gives `null`, and Kotlin sees the types as never null:

```kotlin
val page = Wiki.english().parse("{{Card|year=1650}} {{card}} == x ==")
val years = page.templates("Card").map { it.value("year").getOrNull() }
check(years == listOf("1650", null)) { "values: $years" }
```

Templates are found and not expanded. **HTML tags, links to the web, bold and italic are text here,** and so are tables and lists among the nodes. What it lacks beside the Scala module and where it differs is in [its list of decisions](DECISIONS.md).
