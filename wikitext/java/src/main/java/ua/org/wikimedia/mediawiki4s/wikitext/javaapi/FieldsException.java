package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.List;
import java.util.stream.Collectors;

/**
 * That a call or a row could not be read into a record; {@link FieldsResult#orElseThrow()} throws
 * it. The message has a line for each field, with what the page has there.
 */
public final class FieldsException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /** The fields that could not be read. */
  private final FieldError[] errors;

  FieldsException(List<FieldError> errors) {
    super(errors.stream().map(FieldError::message).collect(Collectors.joining("\n")));
    this.errors = errors.toArray(FieldError[]::new);
  }

  /**
   * Every field that could not be read, in the order of the record's components.
   *
   * @return the errors, at least one
   */
  public List<FieldError> errors() {
    return List.of(errors);
  }
}
