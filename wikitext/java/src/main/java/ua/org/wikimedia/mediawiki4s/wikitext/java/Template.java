package ua.org.wikimedia.mediawiki4s.wikitext.java;

import static java.util.Objects.requireNonNull;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import scala.jdk.javaapi.CollectionConverters;
import scala.jdk.javaapi.OptionConverters;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;
import ua.org.wikimedia.mediawiki4s.wikitext.TemplateCall;

/**
 * A <code>{{…}}</code> of a page: a call of a template, and also of a parser function or a variable,
 * which only the wiki's words tell from one. Its name and values are the text without comments:
 * templates inside are left as they are written, and nothing is expanded.
 *
 * <p>Two are equal when they are the same call of the same page.
 */
public final class Template {

  private final Document document;
  private final TemplateCall call;
  private Node.@Nullable Call node;
  private @Nullable Map<String, String> values;

  Template(Document document, TemplateCall call) {
    this.document = document;
    this.call = call;
  }

  /**
   * The name as it is written, without blanks around; of a function its first argument too, which
   * follows the {@code :}.
   *
   * @return the name
   */
  public String name() {
    return call.name();
  }

  /**
   * The page that is called, as the wiki writes its title.
   *
   * @return the title, such as {@code Template:Example}; empty for a function, for a name with a
   *     template or a parameter in it or one that no page can have, for a page of another wiki, and
   *     for a subpage (<code>{{/x}}</code>), which is read from the title of the page it stands on
   */
  public Optional<String> title() {
    return OptionConverters.toJava(call.title());
  }

  /**
   * Whether this is a parser function or a variable. <code>{{#if:x}}</code> is one and <code>{{if:x}}
   * </code> calls a template: most functions need their {@code #}. Any name with {@code #} first is
   * taken for a function, also one that the wiki does not know and shows as text.
   *
   * @return whether it is one
   */
  public boolean isFunction() {
    return call.isFunction();
  }

  /**
   * Whether anything may be called by this name.
   *
   * @return {@code false} for a name that no page can have, such as <code>{{a[b}}</code>: the wiki
   *     shows the call as text
   */
  public boolean isCallable() {
    return call.isCallable();
  }

  /**
   * The call among the nodes of its page.
   *
   * @return the node
   */
  public Node.Call node() {
    Node.Call made = node;
    if (made == null) {
      made = new Node.Call(document, call.node());
      node = made;
    }
    return made;
  }

  /**
   * The value of one argument.
   *
   * @param name its name; one without a name has its number, {@code "1"} for the first
   * @return the value; empty when the call lacks it, and the empty text when it is there without a
   *     value
   */
  public Optional<String> value(String name) {
    return OptionConverters.toJava(call.value(requireNonNull(name, "name")));
  }

  /**
   * The values by name, in the order of the text. Of a name given twice the last value counts, and
   * it stands where the name was first given. An argument without a name is numbered among those
   * without one and keeps the blanks around its value; a named one loses them. Of a function these
   * are the arguments after the first {@code |}.
   *
   * @return a map that cannot be changed
   */
  public Map<String, String> values() {
    Map<String, String> made = values;
    if (made == null) {
      made =
          Collections.unmodifiableMap(
              new LinkedHashMap<>(CollectionConverters.asJava(call.values())));
      values = made;
    }
    return made;
  }

  /**
   * Whether {@code other} is the same call of the same page.
   *
   * @param other what it is compared with
   * @return whether they are the same call
   */
  @Override
  public boolean equals(@Nullable Object other) {
    return other instanceof Template template && call == template.call;
  }

  /**
   * A number of the call.
   *
   * @return the same number for equal calls
   */
  @Override
  public int hashCode() {
    return call.hashCode();
  }

  /**
   * Its place, and nothing of the page.
   *
   * @return a short text for a log
   */
  @Override
  public String toString() {
    return "Template[start=" + call.plain().span().start() + ", end=" + call.plain().span().end()
        + "]";
  }
}
