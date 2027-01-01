package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.List;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * A cell of a {@link Table}, or its caption. Its place has all of it from its mark on.
 *
 * <p>The links and calls in it are those of the page that it {@link #contains(Node)}. MediaWiki cuts
 * a table before it reads links, so a link of the page may reach over two cells and is in none of
 * them: {@code [[a||b]]}.
 */
public final class TableCell extends Piece {

  private final ua.org.wikimedia.mediawiki4s.wikitext.TableCell cell;

  TableCell(Document document, ua.org.wikimedia.mediawiki4s.wikitext.TableCell cell) {
    super(document, cell.span());
    this.cell = cell;
  }

  /**
   * The place of what stands behind its attributes, with the blanks around that.
   *
   * @return the place
   */
  public Span content() {
    return Span.of(cell.content());
  }

  /**
   * The place of its attributes, such as {@code rowspan="2"}.
   *
   * @return the place, an empty one when it has none
   */
  public Span attributes() {
    return Span.of(cell.attributes());
  }

  /**
   * Whether it is written with a {@code !}.
   *
   * @return whether it is a heading
   */
  public boolean isHeader() {
    return cell.isHeader();
  }

  /**
   * How many rows it covers, at most 65,534, as in a browser. {@code rowspan="0"}, all the rows that
   * follow, is 65,534.
   *
   * @return the number, 1 for most
   */
  public int rowspan() {
    return cell.rowspan();
  }

  /**
   * How many columns it covers, at most 1,000, as in a browser.
   *
   * @return the number, 1 for most
   */
  public int colspan() {
    return cell.colspan();
  }

  /**
   * The source of {@link #content()} without comments and without blanks at its ends. Its links and
   * marks stay as they are written, and nothing in it is expanded. It is made anew each time.
   *
   * @return its wikitext
   */
  public String text() {
    return cell.text();
  }

  /**
   * What a reader sees of it, in one line: the label of a link, or its target without one, and
   * characters for their codes. Left out are files, footnotes, categories, the tags of HTML, the
   * marks of bold and italic text, headings and lists, and the {@link #tables()} in it. A call stays
   * as it is written, since only the wiki knows its words. Every run of blanks is one, a no-break
   * space and a {@code <br>} too.
   *
   * @return its words
   */
  public String words() {
    return cell.words();
  }

  /**
   * The tables that begin in it, without the ones in these.
   *
   * @return the tables
   */
  public List<Table> tables() {
    return Scala.list(cell.tables(), table -> new Table(document, table));
  }

  /**
   * Whether a node stands in it: {@code page.links().stream().filter(cell::contains)}.
   *
   * @param node a node of the same page
   * @return whether it holds the node
   * @throws IllegalArgumentException for a node of another page
   */
  public boolean contains(Node node) {
    return holds(node);
  }
}
