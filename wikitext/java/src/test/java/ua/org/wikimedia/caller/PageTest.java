package ua.org.wikimedia.caller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;
import static ua.org.wikimedia.caller.Refusals.assertRefusesNull;
import static ua.org.wikimedia.caller.Refusals.refusal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Category;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Node;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Piece;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Span;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Template;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** What a page gives, how its parts compare and print, and that threads may share it. */
class PageTest {

  private static final String SOURCE =
      "{{card|name=Castle|year= 1650 |x|name=Tower}} [[a|b]] [[Category:Example files|key]] "
          + "{{#if:a|b}} {{a[b}} <ref>{{Card}}</ref>";

  private final Page page = Wiki.english().parse(SOURCE);

  /** Another page of the same text. */
  private final Page again = Wiki.english().parse(SOURCE);

  @Test
  void givesItsSourceAndTheTextOfANode() {
    assertEquals(SOURCE, page.source());
    assertEquals("[[a|b]]", page.text(page.links().getFirst()));
    assertEquals("card", page.text(new Span(2, 6)));
    assertThrows(
        IndexOutOfBoundsException.class, () -> page.text(new Span(0, SOURCE.length() + 1)));
  }

  @Test
  void givesTheTextOfAPartAndOfAnArgument() {
    Node.Call card = page.templates("Card").getFirst().node();
    assertEquals("card", page.text(card.name()));
    Node.Argument year = card.arguments().get(1);
    assertEquals("year= 1650 ", page.text(year));
    assertEquals(" 1650 ", page.text(year.value()));
    assertEquals(SOURCE, page.nodes().stream().map(page::text).collect(Collectors.joining()));
  }

  @Test
  void refusesTheTextOfAPieceOfAnotherPage() {
    Node.Link other = again.links().getFirst();
    assertTrue(refusal(() -> page.text(other)).contains("another page"));
    assertTrue(refusal(() -> page.text(other.target())).contains("another page"));
  }

  @Test
  void givesTheCallsOfATemplateByItsNameAsTheWikiComparesNames() {
    assertEquals(4, page.templates().size());
    assertEquals(
        List.of("card", "Card"),
        page.templates("Template:card").stream().map(Template::name).toList());
    assertEquals(0, page.templates("a[b").size());
  }

  @Test
  void givesTheValuesOfACall() {
    Template card = page.templates("Card").getFirst();
    assertEquals(Optional.of("Template:Card"), card.title());
    assertEquals(Optional.of("1650"), card.value("year"));
    assertEquals(Optional.of("Tower"), card.value("name"));
    assertEquals(Optional.empty(), card.value("none"));
    assertEquals(Map.of("name", "Tower", "year", "1650", "1", "x"), card.values());
  }

  @Test
  void givesTheValuesOfACallInTheirOrder() {
    // A map that does not keep the order gives these names in another one.
    Page made = Wiki.english().parse("{{card|name=Tower|year=1650|x|type=keep}}");
    assertEquals(
        List.of("name", "year", "1", "type"),
        List.copyOf(made.templates().getFirst().values().keySet()));
  }

  @Test
  void tellsFunctionsAndNamesThatNoPageCanHave() {
    Template function = page.templates().get(1);
    assertTrue(function.isFunction());
    assertTrue(function.isCallable());
    assertFalse(function.title().isPresent());
    Template impossible = page.templates().get(2);
    assertFalse(impossible.isFunction());
    assertFalse(impossible.isCallable());
  }

  @Test
  void givesItsCategoriesWithTheirSortKeys() {
    Category category = page.categories().getFirst();
    assertEquals("Example files", category.name());
    assertEquals(Optional.of("key"), category.sortKey());
    assertEquals(page.links().get(1), category.link());
    assertEquals("Category:Example files", page.target(category.link()));
    assertEquals(List.of(category), page.categories());
    assertNotEquals(again.categories().getFirst(), category);
    assertEquals(category.link().hashCode(), category.hashCode());
    assertEquals("Category[start=54, end=84]", category.toString());
  }

  @Test
  void givesTheTargetOfARedirectAsACategoryAndNoneOfAGallerysCaptions() {
    Page redirect = Wiki.english().parse("#REDIRECT [[Category:Example files]]");
    assertEquals(
        List.of("Example files"), redirect.categories().stream().map(Category::name).toList());
    Page gallery =
        Wiki.english().parse("<gallery>\nExample.jpg|[[Category:Example files]]\n</gallery>");
    assertEquals(0, gallery.categories().size());
  }

  @Test
  void refusesALinkOfAnotherPage() {
    Node.Link other = again.links().getFirst();
    assertTrue(refusal(() -> page.target(other)).contains("another page"));
  }

  @Test
  void hasEqualNodesWhereTheyStandAtOnePlaceOfOnePage() {
    List<Node> once = page.all().toList();
    List<Node> twice = page.all().toList();
    assertEquals(once, twice);
    assertEquals(once.hashCode(), twice.hashCode());
    assertEquals(page.all().count(), page.all().distinct().count());
    assertNotEquals(again.nodes(), page.nodes());

    Template card = page.templates().getFirst();
    assertEquals(card.node(), page.nodes().getFirst());
    assertEquals(card, page.templates("Card").getFirst());
    assertEquals(card.hashCode(), page.templates("Card").getFirst().hashCode());
    assertNotEquals(again.templates().getFirst(), card);

    Node.Part name = card.node().name();
    assertEquals(assertInstanceOf(Node.Call.class, page.nodes().getFirst()).name(), name);
    assertNotEquals(name, name.nodes().getFirst());
    assertNotEquals(name.nodes().getFirst(), name);
  }

  @Test
  void printsTheKindAndPlaceOfNodesAndNothingOfThePage() {
    assertEquals("Link[start=46, end=53]", page.links().getFirst().toString());
    assertEquals("Template[start=0, end=45]", page.templates().getFirst().toString());
    assertEquals(
        "Argument[start=7, end=18]",
        page.templates().getFirst().node().arguments().getFirst().toString());
    assertFalse(page.toString().contains("Castle"));
  }

  @Test
  void refusesToHaveItsListsAndMapsChanged() {
    Template card = page.templates().getFirst();
    Node.Link link = page.links().getFirst();
    List<List<?>> lists =
        List.of(
            page.nodes(),
            page.templates(),
            page.templates("Card"),
            page.links(),
            page.categories(),
            link.parts(),
            link.target().nodes(),
            card.node().arguments(),
            card.node().name().nodes());
    for (List<?> list : lists) {
      assertThrows(UnsupportedOperationException.class, () -> list.remove(0));
    }
    Map<String, String> values = card.values();
    assertThrows(UnsupportedOperationException.class, () -> values.put("a", "b"));
    assertThrows(UnsupportedOperationException.class, () -> values.remove("year"));
  }

  @Test
  void makesItsListsOnce() {
    assertSame(page.nodes(), page.nodes());
    assertSame(page.templates(), page.templates());
    assertSame(page.links(), page.links());
    assertSame(page.links().getFirst().target().nodes(), page.links().getFirst().target().nodes());
  }

  @Test
  void isReadByManyThreadsAtOnce() throws Exception {
    int threads = 4;
    List<String> alone = everythingOf(page);
    for (int round = 0; round < 50; round++) {
      Page shared = Wiki.english().parse(SOURCE);
      try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
        Callable<List<String>> read = () -> everythingOf(shared);
        for (Future<List<String>> answer : pool.invokeAll(Collections.nCopies(threads, read))) {
          assertEquals(alone, answer.get());
        }
      }
    }
  }

  /** Whatever a page tells of itself, as lines. */
  private static List<String> everythingOf(Page page) {
    List<String> lines = new ArrayList<>();
    page.nodes().forEach(node -> lines.add(node.toString()));
    page.all().forEach(node -> lines.add(node + " " + partsOf(node)));
    for (Template call : page.templates()) {
      lines.add(
          "%s %s %s %s %s %s"
              .formatted(
                  call.node(),
                  call.name(),
                  call.title(),
                  call.isFunction(),
                  call.isCallable(),
                  call.values()));
    }
    page.links().forEach(link -> lines.add(link + " " + page.target(link)));
    page.categories()
        .forEach(it -> lines.add(it.name() + " " + it.sortKey() + " " + partsOf(it.link())));
    return lines;
  }

  /** What a node holds, by kind and place. */
  private static List<Object> partsOf(Node node) {
    return switch (node) {
      case Node.Call call -> partsOf(call.name(), call.arguments());
      case Node.Parameter parameter -> partsOf(parameter.name(), parameter.defaults());
      case Node.Extension tag -> List.of(tag.tag(), tag.content(), tag.children());
      case Node.Heading heading ->
          List.of(heading.level(), heading.number(), heading.children());
      case Node.Link link ->
          List.of(
              link.target(),
              link.target().nodes(),
              link.parts(),
              link.parts().stream().map(Node.Part::nodes).toList());
      case Node.Text text -> List.of();
      case Node.Comment comment -> List.of();
      case Node.Ignored ignored -> List.of();
    };
  }

  private static List<Object> partsOf(Node.Part name, List<Node.Argument> arguments) {
    return List.of(
        name,
        name.nodes(),
        arguments,
        arguments.stream().map(it -> it.name().map(Node.Part::nodes)).toList(),
        arguments.stream().map(it -> it.value().nodes()).toList());
  }

  @Test
  void refusesNullByTheNameOfTheArgument() {
    assertRefusesNull("wikitext", () -> Wiki.english().parse(null));
    assertRefusesNull("wikitext", () -> Wiki.english().parseTranscluded(null));
    assertRefusesNull("name", () -> page.templates(null));
    assertRefusesNull("name", () -> page.templates().getFirst().value(null));
    assertRefusesNull("span", () -> page.text((Span) null));
    assertRefusesNull("piece", () -> page.text((Piece) null));
    assertRefusesNull("link", () -> page.target(null));
  }

  /** Pages of about 2 MB with 50,000 openings in one another. */
  static Stream<Arguments> hostilePages() {
    int deep = 50_000;
    String rest = "a line of text\n".repeat(100_000);
    return Stream.of(
        argumentSet("calls", "{{a|b=".repeat(deep) + "c" + "}}".repeat(deep) + rest),
        argumentSet("braces", "{".repeat(deep) + "a" + "}".repeat(deep) + rest),
        argumentSet("calls that never end", "{{a|".repeat(deep) + rest),
        argumentSet("links", "[[a|".repeat(deep) + "b" + "]]".repeat(deep) + rest));
  }

  @ParameterizedTest
  @MethodSource("hostilePages")
  void takesNoStackForTheDepthOfAHostilePage(String wikitext) throws Exception {
    Page hostile = Wiki.english().parse(wikitext);
    Page other = Wiki.english().parse(wikitext);
    onSmallStack(
        () -> {
          List<Node> nodes = hostile.all().toList();
          assertFalse(nodes.isEmpty());
          // Not by assertEquals, which would print the nodes when they differ.
          assertTrue(nodes.equals(hostile.all().toList()));
          assertTrue(hostile.nodes().equals(hostile.nodes()));
          assertFalse(hostile.nodes().equals(other.nodes()));
          // These have only to come to an end.
          nodes.hashCode();
          hostile.nodes().hashCode();
          hostile.templates().hashCode();
          assertFalse(nodes.toString().isEmpty());
          assertFalse(hostile.nodes().toString().isEmpty());
          assertFalse(hostile.toString().isEmpty());
          return null;
        });
  }

  /** Runs {@code work} where whatever takes a call for each level of a deep page fails. */
  private static void onSmallStack(Callable<Void> work) throws Exception {
    FutureTask<Void> task = new FutureTask<>(work);
    new Thread(null, task, "small stack", 256 * 1024).start();
    task.get();
  }
}
