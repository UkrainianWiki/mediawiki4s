package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import static java.util.Objects.requireNonNull;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.util.Optional;
import java.util.function.Function;
import scala.jdk.javaapi.OptionConverters;
import scala.util.Either;
import scala.util.Left;
import scala.util.Right;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;
import ua.org.wikimedia.mediawiki4s.wikitext.FieldReader$;

/**
 * Makes a component of a record from what the page has for it. {@link
 * RecordReader#reading(Class, FieldReader)} takes one for a type of your own, made of another:
 *
 * <pre>{@code
 * FieldReader<Year> year = FieldReader.text().map(Year::parse);
 * }</pre>
 *
 * @param <A> what it makes
 */
public final class FieldReader<A> {

  private static final FieldReader$ OWN = FieldReader$.MODULE$;

  private static final FieldReader<String> TEXT = new FieldReader<>(page -> OWN.text());

  private static final FieldReader<TableCell> CELL =
      new FieldReader<>(
          page -> OWN.given_FieldReader_TableCell().map(cell -> new TableCell(page, cell)));

  /** The parser's reader for a page: a cell knows the page that it is of. */
  private final Function<Document, ua.org.wikimedia.mediawiki4s.wikitext.FieldReader<A>> own;

  private FieldReader(Function<Document, ua.org.wikimedia.mediawiki4s.wikitext.FieldReader<A>> own) {
    this.own = own;
  }

  /**
   * The text as it is. A cell without words that is not empty, as one with a picture only, is an
   * error and not taken for an empty one. So is one that covers several columns, for it may be a
   * heading of the rows below and no value of any column; one that covers several rows is the value
   * of each.
   *
   * @return the reader for {@code String}
   */
  public static FieldReader<String> text() {
    return TEXT;
  }

  /**
   * The cell of a table's row, for its links and its source. The parameter of a call is none.
   *
   * @return the reader for {@link TableCell}
   */
  public static FieldReader<TableCell> cell() {
    return CELL;
  }

  /**
   * A number: digits, with a sign or without, and {@code point} between digits. Every digit is kept.
   * {@code point} never parts thousands: with a comma {@code 1,200} is 1.200. {@code BigDecimal} is
   * read with a {@code .} unless a reader says otherwise.
   *
   * @param point what the wiki writes where English has a point
   * @return the reader, for {@code BigDecimal}
   * @throws IllegalArgumentException for a letter, a digit, a sign or a blank
   */
  public static FieldReader<BigDecimal> decimal(char point) {
    ua.org.wikimedia.mediawiki4s.wikitext.FieldReader<BigDecimal> number;
    try {
      number = OWN.decimal(point).map(scala.math.BigDecimal::bigDecimal);
    } catch (IllegalArgumentException refused) {
      throw new IllegalArgumentException(
          "the mark of a number is a letter, a digit, a sign or a blank", refused);
    }
    return new FieldReader<>(page -> number);
  }

  /** The whole numbers; the parser has them as objects. */
  static FieldReader<Integer> wholeNumber() {
    return new FieldReader<>(page -> OWN.given_FieldReader_Int().map(Integer.class::cast));
  }

  static FieldReader<Long> longNumber() {
    return new FieldReader<>(page -> OWN.given_FieldReader_Long().map(Long.class::cast));
  }

  /**
   * What {@code change} makes of the value that this one reads. An {@link IllegalArgumentException}
   * or a {@link DateTimeException} that it throws, as {@code Year.parse} and the {@code valueOf} of an
   * enumeration do, says that the value cannot be read, and its message is the reason. Any other
   * exception is a fault of {@code change} and comes out of {@link Fields#to(RecordReader)}.
   *
   * @param change what is made of a value
   * @param <B> what the new reader makes
   * @return the new reader
   */
  public <B> FieldReader<B> map(Function<? super A, ? extends B> change) {
    requireNonNull(change, "change");
    return new FieldReader<>(page -> own.apply(page).emap(value -> changed(change, value)));
  }

  private static <A, B> Either<String, B> changed(
      Function<? super A, ? extends B> change, A value) {
    try {
      return new Right<>(requireNonNull(change.apply(value), "a reader made null of a value"));
    } catch (IllegalArgumentException | DateTimeException refused) {
      String reason = refused.getMessage();
      return new Left<>(reason == null || reason.isBlank() ? refused.getClass().getSimpleName() : reason);
    }
  }

  /** Nothing for what is absent, empty or only blanks. */
  FieldReader<Optional<A>> optional() {
    return new FieldReader<>(
        page -> OWN.given_FieldReader_Option(own.apply(page)).map(OptionConverters::toJava));
  }

  ua.org.wikimedia.mediawiki4s.wikitext.FieldReader<A> of(Document page) {
    return own.apply(page);
  }
}
