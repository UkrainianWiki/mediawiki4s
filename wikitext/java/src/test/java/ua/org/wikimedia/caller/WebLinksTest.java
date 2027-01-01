package ua.org.wikimedia.caller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.WebLink;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** Links to the web of a page. That each reads as in Scala is in {@code SameAsScalaSpec}. */
class WebLinksTest {

  private final Page page =
      Wiki.english()
          .parse(
              "[https://example.org/a?b&amp;c the ''report''], https://example.org/b."
                  + " {{cite web|url=https://example.org/c|title=d}}");

  @Test
  void givesWhereTheLinksLeadTo() {
    assertEquals(
        List.of("https://example.org/a?b&c", "https://example.org/b", "https://example.org/c"),
        page.webLinks().stream().map(WebLink::target).toList());
  }

  @Test
  void givesTheLabelOfALinkInBrackets() {
    WebLink report = page.webLinks().getFirst();
    assertFalse(report.isBare());
    assertEquals(Optional.of("the report"), report.words());
    assertEquals(Optional.of("the ''report''"), report.label().map(page::text));
    assertEquals("https://example.org/a?b&amp;c", page.text(report.address()));
    assertEquals("[https://example.org/a?b&amp;c the ''report'']", page.text(report));
  }

  @Test
  void givesABareAddressWithoutALabel() {
    WebLink bare = page.webLinks().get(1);
    assertTrue(bare.isBare());
    assertEquals(Optional.empty(), bare.label());
    assertEquals(Optional.empty(), bare.words());
    assertEquals(bare.span(), bare.address());
  }
}
