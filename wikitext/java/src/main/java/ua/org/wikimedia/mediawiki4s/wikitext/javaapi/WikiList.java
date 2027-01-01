package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.List;
import org.jspecify.annotations.Nullable;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * A list that lines with marks make, or one that the page writes in HTML ({@link #isHtml()}), as
 * MediaWiki's HTML has it; {@link Page#lists()} gives them. It begins with the first mark and ends
 * with the last line, or it goes from {@code <ul>} to {@code </ul>}. A list that stands in an item of
 * another one is in {@link ListItem#lists()}.
 *
 * <p>MediaWiki ends a list of marks at each line that has no marks, at an empty one too. So a call alone on
 * its line ends it here: whether it gives more items only the text of the page with its templates
 * expanded can tell.
 */
public final class WikiList extends Piece {

  private final ua.org.wikimedia.mediawiki4s.wikitext.WikiList list;
  private @Nullable List<ListItem> items;

  WikiList(Document document, ua.org.wikimedia.mediawiki4s.wikitext.WikiList list) {
    super(document, list.span());
    this.list = list;
  }

  /**
   * Whether it is written as {@code <ul>}, {@code <ol>} or {@code <dl>}.
   *
   * @return {@code false} for a list of marks, also for one in an item in HTML
   */
  public boolean isHtml() {
    return list.isHtml();
  }

  /**
   * What it is by its marks or its tag.
   *
   * @return the kind
   */
  public ListKind kind() {
    return ListKind.of(list.kind());
  }

  /**
   * Its items, without those of the lists under them. A list in HTML may have none: what is in it
   * but in no item is not given.
   *
   * @return the items in the order of the text
   */
  public List<ListItem> items() {
    List<ListItem> made = items;
    if (made == null) {
      made = Scala.list(list.items(), item -> new ListItem(document, item));
      items = made;
    }
    return made;
  }
}
