package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

/** What a {@link WikiList} is by its marks. */
public enum ListKind {

  /** Of lines with {@code *}. */
  BULLETS,

  /** Of lines with {@code #}. */
  NUMBERS,

  /**
   * Of terms and what is said of them, {@code ;} and {@code :}. A {@code :} that only moves a text to
   * the right makes one too.
   */
  DEFINITIONS;

  static ListKind of(ua.org.wikimedia.mediawiki4s.wikitext.ListKind own) {
    return switch (own.toString()) {
      case "Bullets" -> BULLETS;
      case "Numbers" -> NUMBERS;
      case "Definitions" -> DEFINITIONS;
      default -> throw Pieces.ofAnotherVersion("a list " + own);
    };
  }
}
