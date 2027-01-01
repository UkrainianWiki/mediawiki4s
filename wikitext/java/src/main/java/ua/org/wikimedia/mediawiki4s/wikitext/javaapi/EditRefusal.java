package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

/** Why a change is refused, by what can be done about it. */
public enum EditRefusal {

  /** The name or the value does not fit there: another one may. */
  VALUE,

  /**
   * What the page has in the call or around it stands in the way, such as a {@code <noinclude>}. A
   * value without markup and {@code =} may still go in; if that is refused too, a person has to look
   * at the page.
   */
  PAGE,

  /**
   * Other calls of the same template would go with the old value, which {@link Swallowed#DROP}
   * allows.
   */
  OTHER_CALLS,

  /** The call is of a function or a variable, or has a name that no page can have. */
  NOT_A_TEMPLATE,

  /**
   * Two of the changes do not go together: make them one after another, each on the text that the one
   * before it gave.
   */
  OVERLAP;

  /** The reason that the parser gives as {@code own}. */
  static EditRefusal of(ua.org.wikimedia.mediawiki4s.wikitext.EditRefusal own) {
    if (own == ua.org.wikimedia.mediawiki4s.wikitext.EditRefusal$.Value) {
      return VALUE;
    } else if (own == ua.org.wikimedia.mediawiki4s.wikitext.EditRefusal$.OtherCalls) {
      return OTHER_CALLS;
    } else if (own == ua.org.wikimedia.mediawiki4s.wikitext.EditRefusal$.NotATemplate) {
      return NOT_A_TEMPLATE;
    } else if (own == ua.org.wikimedia.mediawiki4s.wikitext.EditRefusal$.Overlap) {
      return OVERLAP;
    }
    return PAGE;
  }
}
