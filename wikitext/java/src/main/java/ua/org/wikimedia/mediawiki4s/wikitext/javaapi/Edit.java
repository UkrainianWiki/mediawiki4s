package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

/**
 * A change of a page that is not made yet. Only {@link Template#set(String, String)} and {@link
 * Template#remove(String)} make one, and only {@link Page#edited(Edit...)} of the page whose call it
 * was puts it in. Two are equal only when they are the same one.
 */
public final class Edit {

  private final ua.org.wikimedia.mediawiki4s.wikitext.Edit own;

  Edit(ua.org.wikimedia.mediawiki4s.wikitext.Edit own) {
    this.own = own;
  }

  ua.org.wikimedia.mediawiki4s.wikitext.Edit own() {
    return own;
  }

  /**
   * How many changes it has, and nothing of the page or of the new value.
   *
   * @return a short text for a log
   */
  @Override
  public String toString() {
    return own.toString();
  }
}
