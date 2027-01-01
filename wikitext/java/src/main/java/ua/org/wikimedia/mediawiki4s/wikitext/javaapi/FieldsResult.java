package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import scala.jdk.javaapi.OptionConverters;
import scala.util.Either;
import ua.org.wikimedia.mediawiki4s.wikitext.FieldErrors;

/**
 * A record that was read from a page, or every field of it that could not be read: a page with a
 * fault is nothing unusual, so it is no exception unless you ask for one.
 *
 * @param <A> the record
 */
public final class FieldsResult<A> {

  private final @Nullable A value;
  private final List<FieldError> errors;

  private FieldsResult(@Nullable A value, List<FieldError> errors) {
    this.value = value;
    this.errors = errors;
  }

  static <A> FieldsResult<A> of(Either<FieldErrors, A> read) {
    return read.fold(
        failed -> new FieldsResult<>(null, Scala.list(failed.errors(), FieldError::new)),
        value -> new FieldsResult<>(value, List.of()));
  }

  /**
   * The record.
   *
   * @return the record; empty when a field could not be read
   */
  public Optional<A> value() {
    return Optional.ofNullable(value);
  }

  /**
   * Every field that could not be read, in the order of the record's components.
   *
   * @return the errors; none when there is a record
   */
  public List<FieldError> errors() {
    return errors;
  }

  /**
   * The record, for a program that cannot go on without it.
   *
   * @return the record
   * @throws FieldsException when a field could not be read, with all such fields
   */
  public A orElseThrow() {
    if (value == null) {
      throw new FieldsException(errors);
    }
    return value;
  }

  /**
   * Whether there is a record, or how many errors, and nothing of the page.
   *
   * @return a short text for a log
   */
  @Override
  public String toString() {
    return "FieldsResult(" + (value == null ? "errors: " + errors.size() : "a record") + ")";
  }
}
