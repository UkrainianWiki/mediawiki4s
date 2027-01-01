package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import scala.jdk.javaapi.CollectionConverters;
import scala.jdk.javaapi.OptionConverters;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * A tag of HTML as the page writes it, {@code <span class="a">}, {@code </span>} or {@code <br>},
 * one of those that MediaWiki allows; {@link Page#tags()} gives them.
 *
 * <p>Nothing is mended: a tag is given also where MediaWiki leaves it out or moves it, and an
 * attribute also where MediaWiki does not pass it on, as {@code onclick}. A tag in a call is given
 * too where the call stands in another tag, so the places of the two overlap.
 */
public final class HtmlTag extends Piece {

  private final ua.org.wikimedia.mediawiki4s.wikitext.HtmlTag tag;
  private @Nullable Map<String, String> attributes;

  HtmlTag(Document document, ua.org.wikimedia.mediawiki4s.wikitext.HtmlTag tag) {
    super(document, tag.span());
    this.tag = tag;
  }

  /**
   * What it is called, in small letters.
   *
   * @return the name, as {@code span}
   */
  public String name() {
    return tag.name();
  }

  /**
   * The attributes by their names in small letters, in the order of the tag. Each value has its
   * codes decoded, no blanks at its ends and one for each run of them; the last of a name counts,
   * and one without a value has an empty one.
   *
   * <p>What {@code <nowiki>} holds counts as if it stood in the tag itself. A call in a value is
   * there as it is written, but for {@code {{!}}}, which is the {@code |} that it gives. One that
   * stands among the attributes may give some, and only the wiki knows them.
   *
   * @return a map that cannot be changed; empty for a tag that ends something
   */
  public Map<String, String> attributes() {
    Map<String, String> made = attributes;
    if (made == null) {
      made =
          Collections.unmodifiableMap(
              new LinkedHashMap<>(CollectionConverters.asJava(tag.attributes())));
      attributes = made;
    }
    return made;
  }

  /**
   * Whether it ends something, as {@code </span>}.
   *
   * @return {@code false} also for {@code <br/>}
   */
  public boolean isEnd() {
    return tag.isEnd();
  }

  /**
   * The next end of its name that belongs to no later tag, also where the two cross others: {@code
   * <b>a<i>b</b>c</i>}. It is looked for in the same text, so not across the braces of a call, and
   * not across the border of a cell of a table. What stands between the two is from the end of
   * this one's place to the start of the other's.
   *
   * @return the tag; empty for one that ends something, for {@code <br>}, {@code <hr>},
   *     {@code <wbr>} and {@code <li/>}, which have no end, and for a {@code <li>}, {@code <p>}
   *     or the like that leaves it out or has it behind the end of what is around it
   */
  public Optional<HtmlTag> end() {
    return OptionConverters.toJava(tag.end()).map(end -> new HtmlTag(document, end));
  }
}
