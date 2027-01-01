package ua.org.wikimedia.caller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.HtmlTag;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Span;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** Tags of HTML of a page. That each reads as in Scala is in {@code SameAsScalaSpec}. */
class TagsTest {

  private final Page page =
      Wiki.english()
          .parse(
              "<SPAN title=\"a &amp;  b\" class=c>the ''report''</span>, one<br>two"
                  + " {{note|<b>three</b>}}");

  @Test
  void givesTheTagsInTheOrderOfTheText() {
    assertEquals(
        List.of("span", "span", "br", "b", "b"), page.tags().stream().map(HtmlTag::name).toList());
    assertEquals(
        List.of(false, true, false, false, true),
        page.tags().stream().map(HtmlTag::isEnd).toList());
  }

  @Test
  void givesTheAttributesInTheOrderOfTheTag() {
    HtmlTag span = page.tags().getFirst();
    assertEquals(Map.of("title", "a & b", "class", "c"), span.attributes());
    assertEquals(List.of("title", "class"), List.copyOf(span.attributes().keySet()));
    HtmlTag many = Wiki.english().parse("<td id=a class=b f=c e=d dir=e lang=f>").tags().getFirst();
    assertEquals(
        List.of("id", "class", "f", "e", "dir", "lang"), List.copyOf(many.attributes().keySet()));
    assertThrows(UnsupportedOperationException.class, () -> span.attributes().clear());
  }

  @Test
  void givesWhatStandsBetweenATagAndItsEnd() {
    HtmlTag span = page.tags().getFirst();
    HtmlTag end = span.end().orElseThrow();
    assertTrue(end.isEnd());
    assertEquals(page.tags().get(1), end);
    assertEquals(Map.of(), end.attributes());
    assertEquals("</span>", page.text(end));
    assertEquals(
        "the ''report''", page.text(new Span(span.span().end(), end.span().start())));
  }

  @Test
  void givesNoEndForALineBreak() {
    HtmlTag br = page.tags().get(2);
    assertFalse(br.isEnd());
    assertEquals(Optional.empty(), br.end());
  }
}
