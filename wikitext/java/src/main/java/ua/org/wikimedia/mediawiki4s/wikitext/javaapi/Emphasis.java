package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * A text that the marks {@code ''}, {@code '''} and {@code '''''} make italic, bold or both; {@link
 * Page#emphasis()} gives them. Its place has the marks.
 *
 * <p>One without an end goes to the end of its line, and has no mark there. Two may stand in one
 * another or cross, {@code '''a ''b''' c''}, and share the five apostrophes at which both begin or
 * end. Each tells only what its own marks say, so the italic one in a bold one is not {@link
 * #isBold()}.
 */
public final class Emphasis extends Piece {

  private final ua.org.wikimedia.mediawiki4s.wikitext.Emphasis emphasis;

  Emphasis(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Emphasis emphasis) {
    super(document, emphasis.span());
    this.emphasis = emphasis;
  }

  /**
   * The place of what stands between the marks.
   *
   * @return the place; of no length for a mark with nothing behind it
   */
  public Span content() {
    return Span.of(emphasis.content());
  }

  /**
   * Whether its own marks make it bold.
   *
   * @return whether it is bold
   */
  public boolean isBold() {
    return emphasis.isBold();
  }

  /**
   * Whether its own marks make it italic.
   *
   * @return whether it is italic
   */
  public boolean isItalic() {
    return emphasis.isItalic();
  }
}
