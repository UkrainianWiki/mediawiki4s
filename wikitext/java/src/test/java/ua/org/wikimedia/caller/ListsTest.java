package ua.org.wikimedia.caller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ua.org.wikimedia.caller.Refusals.assertRefusesNull;
import static ua.org.wikimedia.caller.Refusals.refusal;

import java.util.List;
import org.junit.jupiter.api.Test;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.ListItem;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.ListKind;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Node;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.WikiList;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** Lists of a page. That each reads as in Scala is in {@code SameAsScalaSpec}. */
class ListsTest {

  private final Page page =
      Wiki.english()
          .parse(
              """
              * [[Kyiv]]
              ** [[Podil]]
              * [[Lviv|L]]

              # one

              ; Area : 839 km²""");

  @Test
  void givesTheListsWithTheirKinds() {
    assertEquals(
        List.of(ListKind.BULLETS, ListKind.NUMBERS, ListKind.DEFINITIONS),
        page.lists().stream().map(WikiList::kind).toList());
    assertEquals("# one", page.text(page.lists().get(1)));
  }

  @Test
  void givesTheItemsAndTheListsUnderThem() {
    List<ListItem> cities = page.lists().getFirst().items();
    assertEquals(List.of("Kyiv", "L"), cities.stream().map(ListItem::words).toList());
    assertEquals(List.of("[[Kyiv]]", "[[Lviv|L]]"), cities.stream().map(ListItem::text).toList());
    assertEquals(" [[Kyiv]]", page.text(cities.getFirst().content()));
    WikiList under = cities.getFirst().lists().getFirst();
    assertEquals(List.of("Podil"), under.items().stream().map(ListItem::words).toList());
    assertEquals(List.of(), cities.get(1).lists());
  }

  @Test
  void tellsATermFromWhatIsSaidOfIt() {
    List<ListItem> items = page.lists().get(2).items();
    assertEquals(List.of(true, false), items.stream().map(ListItem::isTerm).toList());
    assertEquals(List.of("Area", "839 km²"), items.stream().map(ListItem::words).toList());
  }

  @Test
  void givesTheListsInHtml() {
    Page html = Wiki.english().parse("* a <ul><li>b</li></ul> c\n\n<dl><dt>d<dd>e</dl>");
    WikiList marks = html.lists().getFirst();
    assertEquals(List.of(false, true), html.lists().stream().map(WikiList::isHtml).toList());
    ListItem item = marks.items().getFirst();
    assertEquals("a c", item.words());
    assertEquals("<ul><li>b</li></ul>", html.text(item.lists().getFirst()));
    List<ListItem> terms = html.lists().get(1).items();
    assertEquals(List.of("d", "e"), terms.stream().map(ListItem::words).toList());
    assertEquals(List.of(true, false), terms.stream().map(ListItem::isTerm).toList());
  }

  @Test
  void tellsWhichLinksStandInAnItem() {
    ListItem kyiv = page.lists().getFirst().items().getFirst();
    List<Node.Link> held = page.links().stream().filter(kyiv::contains).toList();
    assertEquals(List.of("Kyiv", "Podil"), held.stream().map(page::target).toList());
    Node ofAnother = Wiki.english().parse("[[a]]").links().getFirst();
    assertTrue(refusal(() -> kyiv.contains(ofAnother)).contains("another page"));
    assertRefusesNull("node", () -> kyiv.contains(null));
  }
}
