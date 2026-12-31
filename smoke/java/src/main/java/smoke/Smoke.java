package smoke;

import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Node;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** A program in Java on the published artifact, built with Maven. */
public final class Smoke {

  private Smoke() {}

  /** Fails with an exception when something is not as it should be. */
  public static void main(String[] args) {
    Wiki wiki = Wiki.builder().language("uk").namespace(10, "Шаблон", "Ш").build();
    Page page = wiki.parse("{{Card|year=1650}} [[a|b]] {{ш:card}}");
    require(page.templates("Card").size() == 2, "calls");
    require(page.templates("Card").get(0).value("year").orElseThrow().equals("1650"), "a value");
    require(wiki.title("ш:приклад").orElseThrow().equals("Шаблон:Приклад"), "a title");
    long links = page.all().filter(node -> node instanceof Node.Link).count();
    require(links == 1, "links");
    String changed =
        page.edited(
            page.templates("Card").stream().map(card -> card.set("year", "1651")).toList());
    require(changed.equals("{{Card|year=1651}} [[a|b]] {{ш:card|year=1651}}"), "a change");
    System.out.println("Java: " + changed);
  }

  private static void require(boolean holds, String what) {
    if (!holds) {
      throw new IllegalStateException(what + " not as expected");
    }
  }
}
