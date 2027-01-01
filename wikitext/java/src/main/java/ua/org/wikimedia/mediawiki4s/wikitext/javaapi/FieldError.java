package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.io.Serializable;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import scala.jdk.javaapi.OptionConverters;

/** A field that could not be read. */
public final class FieldError implements Serializable {

  private static final long serialVersionUID = 1L;

  /** What the wiki calls it. */
  private final String name;

  /** What the page has there. */
  private final @Nullable String text;

  /** Why it could not be read. */
  private final String reason;

  /** All of it in one line. */
  private final String message;

  FieldError(ua.org.wikimedia.mediawiki4s.wikitext.FieldError error) {
    this.name = error.name();
    this.text = OptionConverters.toJava(error.text()).orElse(null);
    this.reason = error.reason();
    this.message = error.message();
  }

  /**
   * What the wiki calls the field.
   *
   * @return the name of the parameter or of the column
   */
  public String name() {
    return name;
  }

  /**
   * What the page has there.
   *
   * @return the text; empty when there is nothing
   */
  public Optional<String> text() {
    return Optional.ofNullable(text);
  }

  /**
   * Why it could not be read.
   *
   * @return the reason, such as {@code not a whole number}
   */
  public String reason() {
    return reason;
  }

  /**
   * The name, the reason and the text in one line; a long text is cut.
   *
   * @return a line for a person
   */
  public String message() {
    return message;
  }

  /**
   * Whether it is the same fault: the same name, text and reason.
   *
   * @param other what it is compared with
   * @return whether the two are equal
   */
  @Override
  public boolean equals(@Nullable Object other) {
    return other instanceof FieldError error
        && name.equals(error.name)
        && Objects.equals(text, error.text)
        && reason.equals(error.reason);
  }

  /**
   * A number by the name, the text and the reason.
   *
   * @return the same number for equal errors
   */
  @Override
  public int hashCode() {
    return Objects.hash(name, text, reason);
  }

  /**
   * The {@link #message()}, so with a text of the page.
   *
   * @return the message
   */
  @Override
  public String toString() {
    return message;
  }
}
