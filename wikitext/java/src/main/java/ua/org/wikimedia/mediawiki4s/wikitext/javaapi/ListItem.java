package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.List;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * An item of a {@link WikiList}. Its place has all of it from its last mark on, with the lists under
 * it, and ends with the last character that the page shows, so before the categories that stand
 * behind the last item. An item in HTML goes from {@code <li>} to its {@code </li>}, if it has one.
 */
public final class ListItem extends Piece {

  private final ua.org.wikimedia.mediawiki4s.wikitext.ListItem item;

  ListItem(Document document, ua.org.wikimedia.mediawiki4s.wikitext.ListItem item) {
    super(document, item.span());
    this.item = item;
  }

  /**
   * The place of its own text, from behind the mark on and without the lists under it. Only a list
   * that has more of the item's text behind it is in it, which tags of HTML make possible; {@link
   * #words()} leave it out.
   *
   * @return the place
   */
  public Span content() {
    return Span.of(item.content());
  }

  /**
   * Whether it stands behind a {@code ;} or is a {@code <dt>}. {@code ; term : text} makes
   * two items, and only the first is a term.
   *
   * @return whether it is a term
   */
  public boolean isTerm() {
    return item.isTerm();
  }

  /**
   * The lists under it. They may stand in one another as deep as a line has marks. An item has no
   * text when its line has more marks than the one before it gave reason for: {@code ** a} alone is a
   * list in an item without a text.
   *
   * @return the lists, without those under them
   */
  public List<WikiList> lists() {
    return Scala.list(item.lists(), list -> new WikiList(document, list));
  }

  /**
   * The source of {@link #content()} without comments and without blanks at its ends. Its links and
   * marks stay as they are written, and nothing in it is expanded.
   *
   * @return its wikitext
   */
  public String text() {
    return item.text();
  }

  /**
   * What a reader sees of it, in one line, as {@link TableCell#words()} has it, without the {@link
   * #lists()} under it and the tables in it.
   *
   * @return its words
   */
  public String words() {
    return item.words();
  }

  /**
   * Whether a node stands in it or in the lists under it.
   *
   * @param node a node of the same page
   * @return whether it holds the node
   * @throws IllegalArgumentException for a node of another page
   */
  public boolean contains(Node node) {
    return holds(node);
  }
}
