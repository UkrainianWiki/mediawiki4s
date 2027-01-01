package ua.org.wikimedia.caller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Emphasis;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** Bold and italic texts of a page. That each reads as in Scala is in {@code SameAsScalaSpec}. */
class EmphasisTest {

  private static Page parse(String text) {
    return Wiki.english().parse(text);
  }

  @Test
  void givesTheNameOfWhatAnArticleIsAbout() {
    Page page = parse("{{Card|name=Old mill}}\nThe '''Old mill''' (''Vodianyi mlyn'') is a mill.");
    Optional<String> name =
        page.emphasis().stream()
            .filter(Emphasis::isBold)
            .findFirst()
            .map(bold -> page.text(bold.content()));
    assertEquals(Optional.of("Old mill"), name);
  }

  @Test
  void givesTheMarksWithThePlaceOfAText() {
    Page page = parse("a ''b'' c");
    Emphasis italic = page.emphasis().getFirst();
    assertTrue(italic.isItalic());
    assertFalse(italic.isBold());
    assertEquals("''b''", page.text(italic));
    assertEquals("b", page.text(italic.content()));
  }

  @Test
  void givesATextThatIsBothOnce() {
    Page page = parse("'''''a'''''");
    assertEquals(1, page.emphasis().size());
    assertTrue(page.emphasis().getFirst().isBold());
    assertTrue(page.emphasis().getFirst().isItalic());
  }

  @Test
  void endsATextWithItsLine() {
    Page page = parse("''a\nb");
    assertEquals(
        List.of("''a"), page.emphasis().stream().map(text -> page.text(text)).toList());
  }

  @Test
  void givesNoneForAPageWithout() {
    assertEquals(List.of(), parse("it's <b>a</b>").emphasis());
  }
}
