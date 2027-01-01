package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import org.jspecify.annotations.Nullable;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * A part of a page with its place: a {@link Node}, or a {@link Node.Part} or {@link Node.Argument} of
 * one. {@link Page#text(Piece)} gives its text. Only this library makes new kinds.
 *
 * <p>Two are equal when they are of the same kind and at the same place of the same page: what they
 * hold follows from that, so comparing them takes no stack, however deep a page nests.
 */
public abstract class Piece {

  final Document document;
  private final Span span;

  Piece(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Span span) {
    this.document = document;
    this.span = new Span(span.start(), span.end());
  }

  /**
   * Its place in the source of its page.
   *
   * @return the place
   */
  public final Span span() {
    return span;
  }

  /**
   * Whether {@code other} is of the same kind and stands at the same place of the same page. A page
   * that is parsed again is another one, also with the same text.
   *
   * @param other what it is compared with
   * @return whether they are the same piece
   */
  @Override
  public final boolean equals(@Nullable Object other) {
    return other instanceof Piece piece
        && getClass() == piece.getClass()
        && document == piece.document
        && span.equals(piece.span);
  }

  /**
   * A number by its place.
   *
   * @return the same number for equal pieces
   */
  @Override
  public final int hashCode() {
    return span.hashCode();
  }

  /**
   * Its kind and its place, and nothing of the page.
   *
   * @return a short text for a log
   */
  @Override
  public final String toString() {
    return getClass().getSimpleName() + "[start=" + span.start() + ", end=" + span.end() + "]";
  }
}
