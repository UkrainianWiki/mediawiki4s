package ua.org.wikimedia.caller;

import java.util.Optional;
import ua.org.wikimedia.mediawiki4s.wikitext.java.Wiki;

/** A program in Java that uses the public face alone. {@code FromJavaSpec} calls it. */
public final class FromJava {

  private FromJava() {}

  /** The title of a page as a wiki of its own namespaces writes it. */
  public static Optional<String> title(String text) {
    Wiki wiki = Wiki.builder().namespace(10, "Example", "E", "Ex").language("en").build();
    return wiki.title(text);
  }
}
