package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.jspecify.annotations.Nullable;
import scala.jdk.javaapi.OptionConverters;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * A piece of a page's source as the parser reads it. New kinds may be added in any release, so a
 * {@code switch} needs a {@code default}: without it, it stops compiling when a kind is added, and a
 * program that is not compiled again fails with a {@link MatchException}. Until the first release
 * that reads HTML tags and links to the web, a kind may get new methods too, such as the attributes
 * of an {@link Extension}.
 *
 * <p>What is no node is a {@link Text} as it is written: the marks of tables ({@code {| … |}}) and
 * lists, which {@link Page#tables()} and {@link Page#lists()} read, tags of HTML, links to the web,
 * and the quotes of bold and italic text.
 *
 * <p>Two nodes are equal when they are of the same kind and stand at the same place of the same
 * page. {@link Page#all()} gives those of every depth, however deep a page nests them; a method of
 * your own that calls itself for each level may run out of stack on a hostile page, which nests
 * tens of thousands.
 */
public abstract sealed class Node extends Piece {

  private Node(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Span span) {
    super(document, span);
  }

  /** Text that is nothing else here. */
  public static final class Text extends Node {
    Text(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Node.Text node) {
      super(document, node.span());
    }
  }

  /** {@code <!-- … -->}. */
  public static final class Comment extends Node {
    Comment(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Node.Comment node) {
      super(document, node.span());
    }
  }

  /**
   * What a page that is viewed does not take as text: {@code <noinclude>}, {@code <onlyinclude>} and
   * their closing tags, each a node of its own, and an {@code <includeonly>} with all that is in it.
   * In a page of {@link Wiki#parseTranscluded(String)} these are a {@code <noinclude>} with all that
   * is in it, the tags {@code <includeonly>} and {@code </includeonly>}, and what stands outside
   * {@code <onlyinclude>}.
   */
  public static final class Ignored extends Node {
    Ignored(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Node.Ignored node) {
      super(document, node.span());
    }
  }

  /**
   * <code>{{name|argument|…}}</code>: a call of a template, a parser function or a variable. {@link
   * Page#templates()} gives the calls with their names and values read.
   */
  public static final class Call extends Node {
    private final ua.org.wikimedia.mediawiki4s.wikitext.Node.Template node;
    private final Part name;
    private @Nullable List<Argument> arguments;

    Call(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Node.Template node) {
      super(document, node.span());
      this.node = node;
      this.name = new Part(document, node.name());
    }

    /**
     * What stands before the first {@code |}; of a function its first argument too, which follows
     * the {@code :}.
     *
     * @return the name as it is written
     */
    public Part name() {
      return name;
    }

    /**
     * What follows each {@code |}.
     *
     * @return the arguments in the order of the text
     */
    public List<Argument> arguments() {
      List<Argument> made = arguments;
      if (made == null) {
        made = Pieces.arguments(document, node.arguments());
        arguments = made;
      }
      return made;
    }
  }

  /** <code>{{{name|default}}}</code>: a parameter of a template. */
  public static final class Parameter extends Node {
    private final ua.org.wikimedia.mediawiki4s.wikitext.Node.Parameter node;
    private final Part name;
    private @Nullable List<Argument> defaults;

    Parameter(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Node.Parameter node) {
      super(document, node.span());
      this.node = node;
      this.name = new Part(document, node.name());
    }

    /**
     * What stands before the first {@code |}.
     *
     * @return the name as it is written
     */
    public Part name() {
      return name;
    }

    /**
     * What follows each {@code |}. MediaWiki takes the first and leaves out the others.
     *
     * @return the defaults in the order of the text
     */
    public List<Argument> defaults() {
      List<Argument> made = defaults;
      if (made == null) {
        made = Pieces.arguments(document, node.defaults());
        defaults = made;
      }
      return made;
    }
  }

  /** The tag of an extension, such as {@code <ref>…</ref>}. */
  public static final class Extension extends Node {
    private final ua.org.wikimedia.mediawiki4s.wikitext.Node.Extension node;
    private @Nullable List<Node> children;

    Extension(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Node.Extension node) {
      super(document, node.span());
      this.node = node;
    }

    /**
     * Its name.
     *
     * @return the name, such as {@code ref}
     */
    public String tag() {
      return node.tag();
    }

    /**
     * What stands between the opening and the closing tag.
     *
     * @return its place; empty for {@code <ref />}
     */
    public Optional<Span> content() {
      return OptionConverters.toJava(node.content())
          .map(span -> new Span(span.start(), span.end()));
    }

    /**
     * The nodes of its content, for a tag that holds wikitext, as {@code <ref>} and {@code <poem>}
     * do.
     *
     * @return the nodes in the order of the text; none for any other tag, such as {@code <nowiki>}
     *     or {@code <gallery>}
     */
    public List<Node> children() {
      List<Node> made = children;
      if (made == null) {
        made = Pieces.nodes(document, node.children());
        children = made;
      }
      return made;
    }
  }

  /** {@code == … ==}. */
  public static final class Heading extends Node {
    private final ua.org.wikimedia.mediawiki4s.wikitext.Node.Heading node;
    private @Nullable List<Node> children;

    Heading(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Node.Heading node) {
      super(document, node.span());
      this.node = node;
    }

    /**
     * Its level.
     *
     * @return a number from 1 to 6
     */
    public int level() {
      return node.level();
    }

    /**
     * The number of the section that begins here, as {@code action=edit&section=…} names it.
     *
     * @return the number, from 1; empty for a heading that begins no section: one in a call, which is
     *     counted all the same, and one whose line begins with a comment or a mark such as {@code
     *     <noinclude>}
     */
    public OptionalInt number() {
      return node.number().isEmpty()
          ? OptionalInt.empty()
          : OptionalInt.of((Integer) node.number().get());
    }

    /**
     * The nodes of its line, the {@code =} too.
     *
     * @return the nodes in the order of the text
     */
    public List<Node> children() {
      List<Node> made = children;
      if (made == null) {
        made = Pieces.nodes(document, node.children());
        children = made;
      }
      return made;
    }
  }

  /**
   * {@code [[target|part|…]]}. A file that is shown has a part for each {@code |}, and its caption
   * may hold links; any other link has one part at most, its label, in which a {@code |} is text. A
   * comment between two brackets that belong together ({@code [<!-- … -->[}) is in the span only.
   */
  public static final class Link extends Node {
    final ua.org.wikimedia.mediawiki4s.wikitext.Node.Link node;
    private final Part target;
    private @Nullable List<Part> parts;

    Link(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Node.Link node) {
      super(document, node.span());
      this.node = node;
      this.target = new Part(document, node.target());
    }

    /**
     * What stands before the first {@code |}. {@link Page#target(Link)} reads it.
     *
     * @return the target as it is written
     */
    public Part target() {
      return target;
    }

    /**
     * What follows each {@code |}.
     *
     * @return the parts in the order of the text
     */
    public List<Part> parts() {
      List<Part> made = parts;
      if (made == null) {
        made = Pieces.parts(document, node.parts());
        parts = made;
      }
      return made;
    }
  }

  /**
   * A run of nodes with nothing between them: a name, a value or a part of a link. It is no node
   * itself.
   */
  public static final class Part extends Piece {
    private final ua.org.wikimedia.mediawiki4s.wikitext.Part part;
    private @Nullable List<Node> nodes;

    Part(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Part part) {
      super(document, part.span());
      this.part = part;
    }

    /**
     * What it is made of.
     *
     * @return the nodes in the order of the text; none when it is empty
     */
    public List<Node> nodes() {
      List<Node> made = nodes;
      if (made == null) {
        made = Pieces.nodes(document, part.nodes());
        nodes = made;
      }
      return made;
    }
  }

  /** What follows a {@code |} of a call or a parameter. It is no node itself. */
  public static final class Argument extends Piece {
    private final @Nullable Part name;
    private final Part value;

    Argument(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Argument argument) {
      super(document, place(argument));
      this.name =
          argument.name().isEmpty() ? null : new Part(document, argument.name().get());
      this.value = new Part(document, argument.value());
    }

    private static ua.org.wikimedia.mediawiki4s.wikitext.Span place(
        ua.org.wikimedia.mediawiki4s.wikitext.Argument argument) {
      ua.org.wikimedia.mediawiki4s.wikitext.Span value = argument.value().span();
      return argument.name().isEmpty()
          ? value
          : new ua.org.wikimedia.mediawiki4s.wikitext.Span(
              argument.name().get().span().start(), value.end());
    }

    /**
     * What stands before the first {@code =}.
     *
     * @return the name as it is written; empty without a {@code =}
     */
    public Optional<Part> name() {
      return Optional.ofNullable(name);
    }

    /**
     * What stands after it, or all of the argument without a name.
     *
     * @return the value as it is written
     */
    public Part value() {
      return value;
    }
  }
}
