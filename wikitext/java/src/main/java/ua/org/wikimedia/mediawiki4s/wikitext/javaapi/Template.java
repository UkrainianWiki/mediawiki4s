package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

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
public final class Template extends Fields {

  private final Document document;
  private final TemplateCall call;
  private Node.@Nullable Call node;
  private @Nullable Map<String, String> values;

  Template(Document document, TemplateCall call) {
    this.document = document;
    this.call = call;
  }

  @Override
  ua.org.wikimedia.mediawiki4s.wikitext.Fields fields() {
    return call;
  }

  @Override
  Document document() {
    return document;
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
   * Sets a parameter, the last one when its name is given twice; {@link Page#edited(Edit...)} puts
   * the change in the page. Only the value changes: the blanks around it stay, and so do comments at
   * its ends. The blanks of a value without a name are part of it, so a line's end after it goes too.
   * For the value that is there already the page stays as it is. A parameter that is missing is
   * added at the end, laid out as the last named one is.
   *
   * <p>The page read again has this value for this name, and every other parameter and call as
   * before, also where another page transcludes it. Where that cannot be promised, the change is
   * refused:
   *
   * <ul>
   *   <li>a value or a name that would read differently: with a {@code |} or a <code>}}</code>
   *       outside links and calls, a bracket or a tag that is not closed, a comment, or blanks at its
   *       ends, but for the value of a parameter without a name;
   *   <li>a value that ends a tag or a comment which is open before it, as a {@code <ref>} in a call
   *       inside a {@code <ref>};
   *   <li>a value with a {@code <noinclude>}, {@code <onlyinclude>} or {@code <includeonly>}, one
   *       that would replace such a mark, and, in a call with such a mark in it, a new parameter and
   *       any value with markup;
   *   <li>one after which a parameter without a name would need a name and lose its blanks;
   *   <li>a call of a function or a variable, or of a name that no page can have;
   *   <li>an old value that holds another call of the same template; {@link #set(String, String,
   *       Swallowed)} may drop it;
   *   <li>a value or a new name with brackets, in a page that nests nearly as many as MediaWiki
   *       opens.
   * </ul>
   *
   * @param name the parameter; one without a name has its number, {@code "1"} for the first
   * @param value its new value
   * @return the change, for this page alone
   * @throws EditRefusedException when the change is refused; the message never has the value
   * @throws IllegalArgumentException for a page of {@link Wiki#parseTranscluded(String)}
   */
  public Edit set(String name, String value) {
    return set(name, value, Swallowed.REFUSE);
  }

  /**
   * The same, told what to do with other calls of this template in the old value.
   *
   * <p>A list's page may be broken before it is changed. In a row with {@code <ref name="x">} for
   * {@code <ref name="x" />} all that follows up to the next {@code </ref>}, more rows too, is the
   * value of the parameter, for MediaWiki as well, and a new value takes the rows away. {@link
   * Swallowed#REFUSE} refuses that, and {@link Swallowed#DROP} takes the calls away with the value; a
   * template that rightly stands in a value of itself needs it. A call without a {@link #title()} is
   * never refused for this.
   *
   * @param name the parameter
   * @param value its new value
   * @param swallowed what to do with the other calls
   * @return the change, for this page alone
   * @throws EditRefusedException when the change is refused
   * @throws IllegalArgumentException for a page of {@link Wiki#parseTranscluded(String)}
   */
  public Edit set(String name, String value, Swallowed swallowed) {
    requireNonNull(name, "name");
    requireNonNull(value, "value");
    requireNonNull(swallowed, "swallowed");
    return new Edit(EditRefusedException.told(() -> call.set(name, value, swallowed.own())));
  }

  /**
   * Removes a parameter; {@link Page#edited(Edit...)} puts the change in the page. All arguments of
   * that name go, each from its {@code |} to the next one or to the <code>}}</code>. Those without a
   * name after a removed one without a name are written with their numbers. For a call that lacks the
   * parameter the change does nothing.
   *
   * <p>As with {@link #set(String, String)}, the page read again has every other parameter and call
   * as before, and a change for which that cannot be promised is refused.
   *
   * @param name the parameter; one without a name has its number
   * @return the change, for this page alone
   * @throws EditRefusedException when the change is refused; the message never has the value
   * @throws IllegalArgumentException for a page of {@link Wiki#parseTranscluded(String)}
   */
  public Edit remove(String name) {
    return remove(name, Swallowed.REFUSE);
  }

  /**
   * The same, told what to do with other calls of this template in the arguments that go, as in
   * {@link #set(String, String, Swallowed)}.
   *
   * @param name the parameter
   * @param swallowed what to do with the other calls
   * @return the change, for this page alone
   * @throws EditRefusedException when the change is refused
   * @throws IllegalArgumentException for a page of {@link Wiki#parseTranscluded(String)}
   */
  public Edit remove(String name, Swallowed swallowed) {
    requireNonNull(name, "name");
    requireNonNull(swallowed, "swallowed");
    return new Edit(EditRefusedException.told(() -> call.remove(name, swallowed.own())));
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
