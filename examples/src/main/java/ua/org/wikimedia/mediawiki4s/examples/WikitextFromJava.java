package ua.org.wikimedia.mediawiki4s.examples;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Category;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Edit;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.FieldReader;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.FieldsResult;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.ListItem;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Node;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.RecordReader;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Table;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.TableCell;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.TableRecord;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Template;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** The snippets of {@code wikitext/java/README.md}. Compiled, never run. */
final class WikitextFromJava {

  private WikitextFromJava() {}

  static void read() {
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
  }

  static String removeSeveral() {
    Wiki wiki = Wiki.english();
    String text = "{{Card|Castle|1650|stone}}";
    for (String name : List.of("1", "2")) {
      Page page = wiki.parse(text);
      text = page.edited(page.templates("Card").get(0).remove(name));
    }
    return text; // {{Card|3=stone}}
  }

  static void describe() throws IOException {
    Wiki saved = Wiki.ofSiteInfo(Files.readString(Path.of("uk.wikipedia.org.json")));
    Wiki byHand =
        Wiki.builder()
            .language("uk")
            .namespace(10, "Шаблон", "Ш")
            .namespace(828, "Модуль", "Module")
            .build();
    System.out.println(byHand.title("ш:приклад")); // Optional[Шаблон:Приклад]
    System.out.println(saved.title("a[b")); // Optional.empty
  }

  static void readTables(Wiki wiki) {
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
  }

  record Site(int id, String name, Optional<BigDecimal> area) {}

  static final RecordReader<Site> SITE =
      RecordReader.of(Site.class)
          .named("id", "ID")
          .reading(BigDecimal.class, FieldReader.decimal(',')); // this wiki writes 12,5

  static void readRecords(Wiki wiki) {
    Page sites = wiki.parse("{{Row|ID=101|name=Old mill|area=12,5}} {{Row|ID=new|area=3}}");
    for (Template row : sites.templates("Row")) {
      FieldsResult<Site> read = row.to(SITE);
      read.value().ifPresent(System.out::println);
      // Site[id=101, name=Old mill, area=Optional[12.5]]
      read.errors().forEach(error -> System.out.println(error.message()));
      // ID: not a whole number: new
      // name: no such parameter
    }
  }

  static String outline(Page page) {
    StringBuilder shown = new StringBuilder();
    page.all()
        .forEach(
            node -> {
              switch (node) {
                case Node.Heading heading -> shown.append(page.text(heading)).append('\n');
                case Node.Link link -> shown.append("  ").append(page.target(link)).append('\n');
                default -> {}
              }
            });
    return shown.toString();
  }
}
