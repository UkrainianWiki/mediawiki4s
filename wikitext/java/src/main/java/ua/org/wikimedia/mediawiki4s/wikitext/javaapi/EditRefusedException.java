package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.function.Supplier;

/**
 * A change that {@link Template#set(String, String)}, {@link Template#remove(String)} or {@link
 * Page#edited(Edit...)} refuses, since the page would not read afterwards as they promise. The
 * message tells the parameter's name and never its value.
 *
 * <p>A mistake of the program, such as a change of another page, is a plain {@link
 * IllegalArgumentException}.
 */
public final class EditRefusedException extends IllegalArgumentException {

  private static final long serialVersionUID = 1L;

  /** Why it is refused. */
  private final EditRefusal reason;

  private EditRefusedException(EditRefusal reason, String message) {
    super(message);
    this.reason = reason;
  }

  /**
   * Why the change is refused, for a program to act on.
   *
   * @return the reason
   */
  public EditRefusal reason() {
    return reason;
  }

  /** What {@code change} gives, its refusal as one of this module. */
  static <A> A told(Supplier<A> change) {
    try {
      return change.get();
    } catch (ua.org.wikimedia.mediawiki4s.wikitext.EditRefusedException refused) {
      throw new EditRefusedException(EditRefusal.of(refused.reason()), refused.getMessage());
    }
  }
}
