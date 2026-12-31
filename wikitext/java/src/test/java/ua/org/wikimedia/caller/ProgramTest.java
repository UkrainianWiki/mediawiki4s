package ua.org.wikimedia.caller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Node;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** Small programs of a user: names of pages, the kinds of nodes and a changed page. */
class ProgramTest {

  @Test
  void namesPages() {
    Wiki wiki = Wiki.builder().namespace(10, "Example", "E", "Ex").language("en").build();
    assertEquals(Optional.of("Example:A page"), wiki.title("ex:a_page"));
    assertEquals(Optional.empty(), wiki.title("a[b"));
  }

  @Test
  void tellsTheKindsOfNodesApart() {
    Page page = Wiki.english().parse("a<!--b-->{{c|{{{d}}}}}<ref/>[[e]]\n== f ==\n<noinclude>");
    assertEquals(
        List.of(
            "text a",
            "comment",
            "call of 1",
            "text c",
            "parameter",
            "text d",
            "tag ref",
            "link to e",
            "text e",
            "text \n",
            "heading 2",
            "text == f ==",
            "text \n",
            "ignored"),
        page.all().map(node -> kind(page, node)).toList());
  }

  /** What a node is; the switch stops compiling when a kind is added. */
  private static String kind(Page page, Node node) {
    return switch (node) {
      case Node.Text text -> "text " + page.text(text.span());
      case Node.Comment comment -> "comment";
      case Node.Ignored ignored -> "ignored";
      case Node.Call call -> "call of " + call.arguments().size();
      case Node.Parameter parameter -> "parameter";
      case Node.Extension tag -> "tag " + tag.tag();
      case Node.Heading heading -> "heading " + heading.level();
      case Node.Link link -> "link to " + page.target(link);
    };
  }

  @Test
  void changesAPage() {
    Page page = Wiki.english().parse("{{card|year = 1650}} {{Card}}");
    assertEquals(
        "{{card|year = 1651}} {{Card|year=1651}}",
        page.edited(
            page.templates("Card").stream().map(card -> card.set("year", "1651")).toList()));
  }
}
