package ua.org.wikimedia.caller;

import java.util.List;
import java.util.Optional;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Node;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** A program in Java that uses the public face alone. {@code FromJavaSpec} calls it. */
public final class FromJava {

  private FromJava() {}

  /** The title of a page as a wiki of its own namespaces writes it. */
  public static Optional<String> title(String text) {
    Wiki wiki = Wiki.builder().namespace(10, "Example", "E", "Ex").language("en").build();
    return wiki.title(text);
  }

  /** What each node of a page is; the switch stops compiling when a kind is added. */
  public static List<String> kinds(String wikitext) {
    Page page = Wiki.english().parse(wikitext);
    return page.all()
        .map(
            node ->
                switch (node) {
                  case Node.Text text -> "text " + page.text(text.span());
                  case Node.Comment comment -> "comment";
                  case Node.Ignored ignored -> "ignored";
                  case Node.Call call -> "call of " + call.arguments().size();
                  case Node.Parameter parameter -> "parameter";
                  case Node.Extension tag -> "tag " + tag.tag();
                  case Node.Heading heading -> "heading " + heading.level();
                  case Node.Link link -> "link to " + page.target(link);
                })
        .toList();
  }

  /** The page with this year in each card. */
  public static String dated(String wikitext, String year) {
    Page page = Wiki.english().parse(wikitext);
    return page.edited(
        page.templates("Card").stream().map(card -> card.set("year", year)).toList());
  }
}
