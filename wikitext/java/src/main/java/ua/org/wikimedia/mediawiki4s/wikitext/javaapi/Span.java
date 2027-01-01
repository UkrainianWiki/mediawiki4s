package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

/**
 * A piece of a page's source, from {@code start} until {@code end}, as {@link
 * String#substring(int, int)} counts. {@link Page#text(Span)} gives its text.
 *
 * @param start where it begins
 * @param end where what follows it begins
 */
public record Span(int start, int end) {

  static Span of(ua.org.wikimedia.mediawiki4s.wikitext.Span own) {
    return new Span(own.start(), own.end());
  }
}
