package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import scala.jdk.javaapi.OptionConverters;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * A table of a page, written as {@code {| … |}} or, when it {@link #isHtml()}, as {@code <table>};
 * {@link Page#tables()} gives them. Rows and cells may be written either way in both. One that is not
 * closed ends with the page.
 */
public final class Table extends Piece {

  private final ua.org.wikimedia.mediawiki4s.wikitext.Table table;
  private @Nullable List<TableRow> rows;
  private @Nullable TableGrid grid;

  Table(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Table table) {
    super(document, table.span());
    this.table = table;
  }

  /**
   * Whether it is written as {@code <table>}. Most such tables are made by templates, so they are in
   * the text of a page with its templates expanded.
   *
   * @return {@code false} for a {@code {| … |}}, also one with rows in HTML
   */
  public boolean isHtml() {
    return table.isHtml();
  }

  /**
   * The place of what stands behind the <code>{|</code>, or in the tag behind its name.
   *
   * @return the place, an empty one when that is nothing
   */
  public Span attributes() {
    return Span.of(table.attributes());
  }

  /**
   * The caption, {@code |+} or {@code <caption>}: the first one, if there are more.
   *
   * @return the caption, read as a cell
   */
  public Optional<TableCell> caption() {
    return OptionConverters.toJava(table.caption()).map(cell -> new TableCell(document, cell));
  }

  /**
   * The rows with a cell: one without any is none in MediaWiki either.
   *
   * @return the rows in the order of the text
   */
  public List<TableRow> rows() {
    List<TableRow> made = rows;
    if (made == null) {
      made = Scala.list(table.rows(), row -> new TableRow(document, row));
      rows = made;
    }
    return made;
  }

  /**
   * The places of what stands in no cell: a text before a row's first cell, a second caption, and
   * above all a call where a row is expected. Look at it before you count the rows: where it is not
   * empty, the table may have more of them than {@link #rows()}.
   *
   * <p>A line of a <code>{|</code> that begins with a call is in it too, though it is a part of the cell
   * before it: only the wiki knows whether it gives rows. They are in the text of the page with its
   * templates expanded. A call elsewhere in a cell may give cells too, and nothing tells of that.
   *
   * @return the places; {@link Page#text(Span)} gives their text
   */
  public List<Span> loose() {
    return Scala.list(table.loose(), Span::of);
  }

  /**
   * The heading of the section in which the table begins.
   *
   * @return the last heading before it; empty when there is none
   */
  public Optional<Node.Heading> section() {
    return OptionConverters.toJava(table.section())
        .map(heading -> new Node.Heading(document, heading));
  }

  /**
   * The table laid out: each merged cell in all the places that it covers.
   *
   * @return the grid
   */
  public TableGrid grid() {
    TableGrid made = grid;
    if (made == null) {
      made = new TableGrid(document, table.grid());
      grid = made;
    }
    return made;
  }

  /**
   * The cells under one heading of the first row, from the top, a merged one once for each row that
   * it covers. A row that ends before the column has none and is left out, so the cells of two
   * columns do not belong together by their numbers: for that there is {@link #records()}.
   *
   * @param heading the {@link TableCell#words()} of the heading
   * @return the cells; empty without such a heading, with more than one, with one over several
   *     columns, when the second row has headings only too, and for a table whose {@link #grid()} is
   *     not whole. Where {@link #loose()} is not empty cells may be missing
   */
  public Optional<List<TableCell>> column(String heading) {
    return OptionConverters.toJava(table.column(requireNonNull(heading, "heading")))
        .map(cells -> Scala.list(cells, cell -> new TableCell(document, cell)));
  }

  /**
   * The rows after the first, each as its cells by the words of the headings above them. A cell under
   * no heading has no name: it is in {@link #grid()} alone. They are made anew each time.
   *
   * @return the rows; empty when the headings do not tell the columns apart: when the first row has
   *     another cell than headings, two of the same words or a merged one, when the second row has
   *     headings only and so belongs to them, and when the {@link #grid()} is not whole. Where {@link
   *     #loose()} is not empty rows may be missing
   */
  public Optional<List<TableRecord>> records() {
    return OptionConverters.toJava(table.records())
        .map(rows -> Scala.list(rows, row -> new TableRecord(document, row)));
  }
}
