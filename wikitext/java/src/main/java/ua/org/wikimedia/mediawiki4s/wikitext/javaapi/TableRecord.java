package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import static java.util.Objects.requireNonNull;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import scala.jdk.javaapi.CollectionConverters;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * A row of a {@link Table} as {@link Table#records()} gives it: its cells by the words of the
 * headings above them.
 */
public final class TableRecord extends Fields {

  private final Document document;
  private final ua.org.wikimedia.mediawiki4s.wikitext.TableRecord record;
  private final Map<String, TableCell> cells;

  TableRecord(Document document, ua.org.wikimedia.mediawiki4s.wikitext.TableRecord record) {
    this.document = document;
    this.record = record;
    Map<String, TableCell> made = new LinkedHashMap<>();
    CollectionConverters.asJava(record)
        .forEach((heading, cell) -> made.put(heading, new TableCell(document, cell)));
    this.cells = Collections.unmodifiableMap(made);
  }

  @Override
  ua.org.wikimedia.mediawiki4s.wikitext.Fields fields() {
    return record;
  }

  @Override
  Document document() {
    return document;
  }

  /**
   * The cell under one heading.
   *
   * @param heading the {@link TableCell#words()} of the heading
   * @return the cell; empty when the table has no such heading, and when the row ends before it
   */
  public Optional<TableCell> cell(String heading) {
    return Optional.ofNullable(cells.get(requireNonNull(heading, "heading")));
  }

  /**
   * The cells by their headings, in the order of the headings. A row that ends early lacks the last
   * ones.
   *
   * @return a map that cannot be changed
   */
  public Map<String, TableCell> cells() {
    return cells;
  }

  /**
   * Whether it is the same row: the same cells under the same headings. {@link Table#records()} makes
   * them anew each time.
   *
   * @param other what it is compared with
   * @return whether the two are equal
   */
  @Override
  public boolean equals(@Nullable Object other) {
    return other instanceof TableRecord row && cells.equals(row.cells);
  }

  /**
   * A number by the headings and the cells.
   *
   * @return the same number for equal rows
   */
  @Override
  public int hashCode() {
    return cells.hashCode();
  }

  /**
   * How many cells it has, and nothing of the page.
   *
   * @return a short text for a log
   */
  @Override
  public String toString() {
    return "TableRecord(" + cells.size() + " cells)";
  }
}
