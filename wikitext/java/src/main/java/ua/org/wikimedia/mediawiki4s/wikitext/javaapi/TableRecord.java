package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import static java.util.Objects.requireNonNull;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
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
}
