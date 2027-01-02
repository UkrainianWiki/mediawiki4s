package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.List;
import org.jspecify.annotations.Nullable;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * A row of a {@link Table}, from its {@code |-}, or from its first cell without one, until the end
 * of its last cell.
 */
public final class TableRow extends Piece {

  private final ua.org.wikimedia.mediawiki4s.wikitext.TableRow row;
  private @Nullable List<TableCell> cells;

  TableRow(Document document, ua.org.wikimedia.mediawiki4s.wikitext.TableRow row) {
    super(document, row.span());
    this.row = row;
  }

  /**
   * The place of what stands behind the {@code |-}. It may lie before {@link #span()}: a caption or
   * a row in HTML may stand between the two.
   *
   * @return the place, an empty one when that is nothing
   */
  public Span attributes() {
    return Span.of(row.attributes());
  }

  /**
   * Its cells as the page has them; {@link Table#grid()} has a cell from above too.
   *
   * @return the cells
   */
  public List<TableCell> cells() {
    List<TableCell> made = cells;
    if (made == null) {
      made = Scala.list(row.cells(), cell -> new TableCell(document, cell));
      cells = made;
    }
    return made;
  }
}
