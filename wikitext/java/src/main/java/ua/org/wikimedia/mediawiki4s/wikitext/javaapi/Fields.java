package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import static java.util.Objects.requireNonNull;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import scala.jdk.javaapi.CollectionConverters;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * Texts by names, which are read into a record: the parameters of a {@link Template}, or the cells
 * of a {@link TableRecord}.
 *
 * <pre>{@code
 * record Site(int id, String name, Optional<BigDecimal> area) {}
 *
 * FieldsResult<Site> site = call.to(Site.class);
 * }</pre>
 *
 * <p>The record tells which fields there are and what each is: a {@code String}, an {@code int} or a
 * {@code long}, a {@code BigDecimal}, a {@link TableCell}, an {@code Optional} of these, or a type
 * for which a {@link RecordReader} has a {@link FieldReader}. A parameter that is absent, empty or
 * only blanks has no value: an empty {@code Optional}, and an error for any other type.
 *
 * <p>The names are those of the record's components, or as a {@link RecordReader} tells; a parameter
 * without a name has its number. The text of a parameter is what {@link Template#value(String)}
 * gives, links and calls as they are written, and that of a cell its {@link TableCell#words()}.
 *
 * <p>What the record's own constructor throws comes out as it is, and is none of the errors, since it
 * is of no one field. To refuse a value as an error, refuse it in {@link FieldReader#map}.
 */
public abstract sealed class Fields permits Template, TableRecord {

  Fields() {}

  abstract ua.org.wikimedia.mediawiki4s.wikitext.Fields fields();

  abstract Document document();

  /**
   * A record, each component by its own name.
   *
   * @param type the record's class
   * @param <A> the record
   * @return the record, or every field that could not be read
   * @throws IllegalArgumentException when a component has a type for which there is no reader
   */
  public final <A extends Record> FieldsResult<A> to(Class<A> type) {
    return to(RecordReader.of(type));
  }

  /**
   * A record by the names and the readers that {@code reader} has. Keep the reader when there are
   * many rows to read.
   *
   * @param reader how the record is read
   * @param <A> the record
   * @return the record, or every field that could not be read
   * @throws IllegalArgumentException when a component has a type for which there is no reader
   */
  public final <A extends Record> FieldsResult<A> to(RecordReader<A> reader) {
    return requireNonNull(reader, "reader").read(this);
  }

  /**
   * {@code value} with the fields that {@code reader} has a name for as the page tells them. Every
   * other component keeps its value, also when there is a parameter of its name, and so does one for
   * which the page has nothing. So only the components with a name need a {@link FieldReader}.
   *
   * @param value the record to begin with
   * @param reader the names; they have to be told for the components that are read by their own name
   *     too
   * @param <A> the record
   * @return the new record, or every field that could not be read
   * @throws IllegalArgumentException when {@code reader} has no names, or one for a component with a
   *     type for which there is no reader
   */
  public final <A extends Record> FieldsResult<A> over(A value, RecordReader<A> reader) {
    requireNonNull(value, "value");
    return requireNonNull(reader, "reader").over(this, value);
  }

  /**
   * The texts that {@code reader} has no name for, by the wiki's names and in the order of the text,
   * without those that are empty. A component that is read by its own name has none told, so its text
   * is given too. A cell without words that is not empty, as one with a picture only, is given by
   * its source.
   *
   * @param reader the names
   * @return a map that cannot be changed
   */
  public final Map<String, String> others(RecordReader<?> reader) {
    return Collections.unmodifiableMap(
        new LinkedHashMap<>(
            CollectionConverters.asJava(
                fields().others(requireNonNull(reader, "reader").names()))));
  }
}
