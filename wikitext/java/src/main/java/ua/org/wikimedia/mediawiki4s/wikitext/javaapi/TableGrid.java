package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.List;
import java.util.Optional;
import scala.jdk.javaapi.OptionConverters;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * The rows of a {@link Table} laid out as a browser does it: a place for each column, up to the
 * first one that has no cell. Where two cells would cover one place, the lower one is given there.
 */
public final class TableGrid {

  private final List<List<Place>> rows;
  private final Optional<Lack> lack;

  TableGrid(Document document, ua.org.wikimedia.mediawiki4s.wikitext.TableGrid grid) {
    this.rows =
        Scala.list(
            grid.rows(),
            row ->
                Scala.list(
                    row,
                    place -> new Place(new TableCell(document, place.cell()), place.isCovered())));
    this.lack = OptionConverters.toJava(grid.lack()).map(Lack::of);
  }

  /**
   * The places, by rows and columns.
   *
   * @return a list for each row
   */
  public List<List<Place>> rows() {
    return rows;
  }

  /**
   * Whether each cell is in all its places.
   *
   * @return {@code false} when {@link #lack()} tells why not
   */
  public boolean isWhole() {
    return lack.isEmpty();
  }

  /**
   * Why the grid is not whole. With {@link Lack#UNKNOWN} and {@link Lack#TOO_LARGE} nothing is laid
   * out: each cell stands only in its own row, and its place there does not tell its column.
   *
   * @return the reason; empty for a grid that is whole
   */
  public Optional<Lack> lack() {
    return lack;
  }

  /** A place in the grid, with the cell that is there. */
  public static final class Place {

    private final TableCell cell;
    private final boolean isCovered;

    private Place(TableCell cell, boolean isCovered) {
      this.cell = cell;
      this.isCovered = isCovered;
    }

    /**
     * The cell that is there, the same one in all the places that it covers.
     *
     * @return the cell
     */
    public TableCell cell() {
      return cell;
    }

    /**
     * Whether the cell only reaches there.
     *
     * @return {@code true} in all places of a merged cell but the first
     */
    public boolean isCovered() {
      return isCovered;
    }
  }

  /** Why a grid is not whole. */
  public enum Lack {

    /** A cell from above goes on behind a column that a row lacks, and is not in that row. */
    GAP,

    /**
     * The source does not tell the columns: rows or cells of the table are written in HTML, {@code
     * <tr>} or {@code <td>}, or an HTML table begins or ends in it (the tags are in {@link
     * Table#loose()}), or a call stands among a cell's attributes, where it may say how much the cell
     * covers.
     */
    UNKNOWN,

    /** The merged cells would fill more than 100,000 places. */
    TOO_LARGE;

    static Lack of(ua.org.wikimedia.mediawiki4s.wikitext.TableGrid.Lack own) {
      return switch (own.toString()) {
        case "Gap" -> GAP;
        case "Unknown" -> UNKNOWN;
        case "TooLarge" -> TOO_LARGE;
        default -> throw Pieces.ofAnotherVersion("a lack " + own);
      };
    }
  }
}
