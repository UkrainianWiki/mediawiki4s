package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import static java.util.Objects.requireNonNull;

import java.util.Optional;

/**
 * A link that puts a page in a category: {@code [[Category:Example files|key]]}. It may get new
 * fields, so read these by their names and not by a pattern with all of them.
 *
 * @param name the category's name without {@code Category:}
 * @param sortKey the text after the first {@code |} as it is written, blanks and calls included and
 *     comments left out; empty for a link without one
 * @param link the link
 */
public record Category(String name, Optional<String> sortKey, Node.Link link) {

  /**
   * Refuses {@code null}.
   *
   * @param name the category's name without {@code Category:}
   * @param sortKey the text after the first {@code |}
   * @param link the link
   */
  public Category {
    requireNonNull(name, "name");
    requireNonNull(sortKey, "sortKey");
    requireNonNull(link, "link");
  }
}
