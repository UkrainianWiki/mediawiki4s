package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.Optional;
import org.jspecify.annotations.Nullable;
import scala.jdk.javaapi.OptionConverters;
import ua.org.wikimedia.mediawiki4s.wikitext.CategoryLink;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * A link that puts a page in a category: {@code [[Category:Example files|key]]}. Two are equal when
 * they are the same link of the same page.
 */
public final class Category {

  private final String name;
  private final @Nullable String sortKey;
  private final Node.Link link;

  Category(Document document, CategoryLink category) {
    this.name = category.name();
    this.sortKey = OptionConverters.toJava(category.sortKey()).orElse(null);
    this.link = new Node.Link(document, category.node());
  }

  /**
   * The category's name.
   *
   * @return the name without {@code Category:}
   */
  public String name() {
    return name;
  }

  /**
   * The text after the first {@code |} as it is written, blanks and calls included and comments left
   * out.
   *
   * @return the sort key; empty for a link without one
   */
  public Optional<String> sortKey() {
    return Optional.ofNullable(sortKey);
  }

  /**
   * The link among the nodes of its page.
   *
   * @return the link
   */
  public Node.Link link() {
    return link;
  }

  /**
   * Whether {@code other} is the same link of the same page.
   *
   * @param other what it is compared with
   * @return whether they are the same
   */
  @Override
  public boolean equals(@Nullable Object other) {
    return other instanceof Category category && link.equals(category.link);
  }

  /**
   * A number by its place.
   *
   * @return the same number for equal categories
   */
  @Override
  public int hashCode() {
    return link.hashCode();
  }

  /**
   * Its place, and nothing of the page.
   *
   * @return a short text for a log
   */
  @Override
  public String toString() {
    return "Category[start=" + link.span().start() + ", end=" + link.span().end() + "]";
  }
}
