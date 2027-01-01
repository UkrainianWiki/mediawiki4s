package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.Optional;
import scala.jdk.javaapi.OptionConverters;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * A link to the web, {@code [https://example.org words]}, or an address that stands by itself;
 * {@link Page#webLinks()} gives them. Its place has the brackets of the first.
 *
 * <p>A call in the address or right behind a bare one is a part of it, since only the wiki knows
 * whether what the call gives goes on with the address.
 */
public final class WebLink extends Piece {

  private final ua.org.wikimedia.mediawiki4s.wikitext.WebLink link;

  WebLink(Document document, ua.org.wikimedia.mediawiki4s.wikitext.WebLink link) {
    super(document, link.span());
    this.link = link;
  }

  /**
   * The place of its address, which for a bare one is that of the link.
   *
   * @return the place
   */
  public Span address() {
    return Span.of(link.address());
  }

  /**
   * The place of what stands behind the address in brackets, without blanks at its ends. MediaWiki
   * shows a number for a link without one.
   *
   * @return the place; empty for a bare address and for a link without a label
   */
  public Optional<Span> label() {
    return OptionConverters.toJava(link.label()).map(Span::of);
  }

  /**
   * Whether it is written without brackets.
   *
   * @return whether it is a bare address
   */
  public boolean isBare() {
    return link.isBare();
  }

  /**
   * Where it leads to, as the page's HTML has it: without comments, its codes decoded, and what no
   * address may have written as {@code %…}. One that begins with {@code //} has the protocol of its
   * page. Calls and parameters in it stay as they are written.
   *
   * @return the address
   */
  public String target() {
    return link.target();
  }

  /**
   * What a reader sees of the label, in one line, as {@link TableCell#words()} has it.
   *
   * @return the words; empty for a link without a label
   */
  public Optional<String> words() {
    return OptionConverters.toJava(link.words());
  }
}
