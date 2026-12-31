package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

/**
 * What {@link Template#set(String, String, Swallowed)} and {@link Template#remove(String,
 * Swallowed)} do when the text that they would take away holds other calls of the same template. In
 * a list of rows that is nearly always a fault of the page: a {@code <ref>} that is not closed makes
 * the rows after it a part of the value.
 */
public enum Swallowed {

  /** The change is refused. */
  REFUSE,

  /** The calls are taken away with the text. */
  DROP;

  ua.org.wikimedia.mediawiki4s.wikitext.Swallowed own() {
    return switch (this) {
      case REFUSE -> ua.org.wikimedia.mediawiki4s.wikitext.Swallowed$.Refuse;
      case DROP -> ua.org.wikimedia.mediawiki4s.wikitext.Swallowed$.Drop;
    };
  }
}
