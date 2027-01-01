package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

/**
 * An answer that does not describe a wiki, by which {@link Wiki#ofSiteInfo(String)} refuses it: no
 * JSON, an error of the wiki, or one that lacks a section. The message tells which, and repeats no
 * more than a few words of the answer.
 */
public final class SiteInfoException extends IllegalArgumentException {

  private static final long serialVersionUID = 1L;

  SiteInfoException(String message) {
    super(message);
  }
}
