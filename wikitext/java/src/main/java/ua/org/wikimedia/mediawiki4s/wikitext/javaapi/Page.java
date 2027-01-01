package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.jspecify.annotations.Nullable;
import scala.jdk.javaapi.CollectionConverters;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/**
 * The text of a page, read as MediaWiki reads it; {@link Wiki#parse(String)} and {@link
 * Wiki#parseTranscluded(String)} make one. Two are equal only when they are the same one: a text
 * that is parsed again is another page.
 *
 * <p>The text is read when it is first asked for, and lists are made when they are first asked for;
 * both are kept as long as the page, and take several times the memory of its text. A program that
 * reads many pages keeps the values and not the pages.
 *
 * <p>Templates are found and not expanded. Among the nodes, tables ({@code {| … |}}) and lists are
 * text, as links to the web, tags of HTML and the marks of bold and italic are: {@link #tables()},
 * {@link #lists()}, {@link #webLinks()}, {@link #tags()} and {@link #emphasis()} read them.
 */
public final class Page {

  private static final int TRAITS =
      Spliterator.ORDERED | Spliterator.DISTINCT | Spliterator.NONNULL | Spliterator.IMMUTABLE;

  private final Document document;
  private @Nullable List<Node> nodes;
  private @Nullable List<Template> templates;
  private @Nullable List<Node.Link> links;
  private @Nullable List<Category> categories;
  private @Nullable List<Table> tables;
  private @Nullable List<WikiList> lists;
  private @Nullable List<WebLink> webLinks;
  private @Nullable List<HtmlTag> tags;
  private @Nullable List<Emphasis> emphasis;

  Page(Document document) {
    this.document = document;
  }

  /**
   * The text that was parsed.
   *
   * @return the whole text
   */
  public String source() {
    return document.source();
  }

  /**
   * The source at one place.
   *
   * @param span a place in this page
   * @return the text there
   * @throws IndexOutOfBoundsException when the page has no such place
   */
  public String text(Span span) {
    requireNonNull(span, "span");
    return document.text(
        new ua.org.wikimedia.mediawiki4s.wikitext.Span(span.start(), span.end()));
  }

  /**
   * The source of a node, or of a part or an argument of one, as it is written.
   *
   * @param piece a piece of this page, such as a {@link Node} or a {@link Table}
   * @return its text
   * @throws IllegalArgumentException for a piece of another page, also of one with the same text
   */
  public String text(Piece piece) {
    if (requireNonNull(piece, "piece").document != document) {
      throw new IllegalArgumentException(
          "a piece is of another page: a text that is parsed again is another one");
    }
    return text(piece.span());
  }

  /**
   * What the page is made of, one after another without a gap.
   *
   * @return the nodes that are in no other
   */
  public List<Node> nodes() {
    List<Node> made = nodes;
    if (made == null) {
      made = Pieces.nodes(document, document.nodes());
      nodes = made;
    }
    return made;
  }

  /**
   * Every node at any depth, in the order of the text, a node before those that it holds. They are
   * found as the stream goes on, and no depth takes stack.
   *
   * @return a new stream
   */
  public Stream<Node> all() {
    return StreamSupport.stream(
            Spliterators.spliteratorUnknownSize(CollectionConverters.asJava(document.all()), TRAITS),
            false)
        .map(node -> Pieces.node(document, node));
  }

  /**
   * Every call of <code>{{…}}</code> at any depth, in the order of the text: of templates, of parser
   * functions and variables, and those whose name no page can have.
   *
   * @return the calls
   */
  public List<Template> templates() {
    List<Template> made = templates;
    if (made == null) {
      made = Scala.list(document.templates(), call -> new Template(document, call));
      templates = made;
    }
    return made;
  }

  /**
   * The calls of one template at any depth, in the order of the text. Names are compared as the wiki
   * compares them: with the namespace's name or without it, {@code _} as a blank, the first letter
   * by the namespace's rule. Calls through a redirect to the template are not among them: ask once
   * more for each redirect's name.
   *
   * @param name the template, such as {@code Example} or {@code Template:Example}
   * @return its calls; none for a name that is no page of this wiki
   */
  public List<Template> templates(String name) {
    return Scala.list(
        document.templates(requireNonNull(name, "name")), call -> new Template(document, call));
  }

  /**
   * Every link at any depth, in the order of the text, a file before the links in its caption.
   *
   * @return the links
   */
  public List<Node.Link> links() {
    List<Node.Link> made = links;
    if (made == null) {
      made = Scala.list(document.links(), link -> new Node.Link(document, link));
      links = made;
    }
    return made;
  }

  /**
   * What a link leads to, as MediaWiki reads it: without comments, and with its characters that are
   * written as codes decoded. Blanks, a {@code :} at its beginning and a part after {@code #} stay,
   * and so does a call in it, as it is written.
   *
   * @param link a link of this page
   * @return its target; {@link Wiki#title(String)} gives the title that it names
   * @throws IllegalArgumentException for a link of another page, also of one with the same text
   */
  public String target(Node.Link link) {
    if (requireNonNull(link, "link").document != document) {
      throw new IllegalArgumentException(
          "a link is of another page: a text that is parsed again is another one");
    }
    return document.target(link.node);
  }

  /**
   * The links that put the page in a category, at any depth and in the order of the text; a category
   * that is named twice is given twice. A link to a category's page, {@code [[:Category:Example]]},
   * is none of them.
   *
   * <p>These are the ones that the page's own text has: a template that it calls may add others, and
   * one in a parameter counts only if the template shows it. Left out is a link with a call or a
   * parameter in its name. Not found is one in a tag whose content is no wikitext here, such as a
   * caption of {@code <gallery>}. The target of a redirect, {@code #REDIRECT [[Category:Example]]},
   * is given though MediaWiki does not put the page there: {@link Wiki#redirect(String)} tells
   * whether a text is one.
   *
   * @return the categories
   */
  public List<Category> categories() {
    List<Category> made = categories;
    if (made == null) {
      made = Scala.list(document.categories(), category -> new Category(document, category));
      categories = made;
    }
    return made;
  }

  /**
   * The tables of the page, written as {@code {| … |}} or as {@code <table>}, in the order in which
   * they begin, one in a cell of another too, cut where MediaWiki cuts them.
   *
   * <p>What only a call could tell is not here: a table that a template makes, or one in an argument
   * of a call. {@link Table#loose()} tells of the calls that may stand for rows. The text of the page
   * with its templates expanded has these tables too, and is read in the same way. Most tables in HTML
   * are made by templates; {@link Table#isHtml()} tells them apart.
   *
   * @return the tables
   */
  public List<Table> tables() {
    List<Table> made = tables;
    if (made == null) {
      made = Scala.list(document.tables(), table -> new Table(document, table));
      tables = made;
    }
    return made;
  }

  /**
   * The lists that lines with {@code *}, {@code #}, {@code :} and {@code ;} make, and those written
   * as {@code <ul>}, {@code <ol>} or {@code <dl>} ({@link WikiList#isHtml()}), in the order of the
   * text, as MediaWiki makes them. Those under an item are in {@link ListItem#lists()}; one that
   * stands right in another list, in no item of it, is given here too. The first one may be in HTML,
   * such as a navigation box has, where a program means lines with marks.
   *
   * <p>What only a call could tell is not here: a list that a template makes, or one in an argument
   * of a call. The text of the page with its templates expanded has these lists too, and is read in
   * the same way. A {@code :} before a table made with marks makes none. The line of a
   * redirect, {@code #REDIRECT [[Example]]}, is given as a list though the page shows none: {@link
   * Wiki#redirect(String)} tells whether a text is one.
   *
   * @return the lists
   */
  public List<WikiList> lists() {
    List<WikiList> made = lists;
    if (made == null) {
      made = Scala.list(document.lists(), list -> new WikiList(document, list));
      lists = made;
    }
    return made;
  }

  /**
   * The links to the web, in brackets and bare, at any depth and in the order of the text, as
   * MediaWiki makes them.
   *
   * <p>An address in a value of a call, {@code {{cite web|url=https://example.org}}}, is given though
   * only the call knows whether it makes a link of it. Not found is one in the name of an argument,
   * as in {@code {{a|https://example.org?b=c}}}, whose value is {@code c}, one that a call begins,
   * and one in a tag whose content is no wikitext here, such as a caption of {@code <gallery>}.
   *
   * @return the links
   */
  public List<WebLink> webLinks() {
    List<WebLink> made = webLinks;
    if (made == null) {
      made = Scala.list(document.webLinks(), link -> new WebLink(document, link));
      webLinks = made;
    }
    return made;
  }

  /**
   * The tags of HTML, those that begin something and those that end it, at any depth and in the order
   * of the text, as MediaWiki reads them. The tags of extensions, as {@code <ref>}, are among the
   * nodes.
   *
   * <p>Not found are {@code <meta>} and {@code <link>}, and a tag that the name of an argument cuts:
   * in {@code {{a|<b class="c">d</b>}}} the {@code =} ends a name, for MediaWiki too, so only the
   * {@code </b>} is one. {@code {{a|1=<b class="c">d</b>}}} has both.
   *
   * @return the tags
   */
  public List<HtmlTag> tags() {
    List<HtmlTag> made = tags;
    if (made == null) {
      made = Scala.list(document.tags(), tag -> new HtmlTag(document, tag));
      tags = made;
    }
    return made;
  }

  /**
   * The bold and italic texts that {@code ''}, {@code '''} and {@code '''''} make, at any depth and in
   * the order of the text, a wider one before those in it, as MediaWiki reads them.
   *
   * <p>Each line is read by itself, and so is each cell, each label of a link, each caption and each
   * value of a call. A mark without an end is given too, often with nothing in it, for which the page
   * shows nothing. {@code <b>} and {@code <i>} are among the {@link #tags()}.
   *
   * @return the texts
   */
  public List<Emphasis> emphasis() {
    List<Emphasis> made = emphasis;
    if (made == null) {
      made = Scala.list(document.emphasis(), one -> new Emphasis(document, one));
      emphasis = made;
    }
    return made;
  }

  /**
   * The source with changes made and nothing else changed. The page itself stays as it is: parse the
   * new text to read it, and find the calls in it anew for more changes.
   *
   * <p>Several parameters may be added to one call: they come in the order of the changes.
   *
   * <p>Changes that overlap are refused:
   *
   * <ul>
   *   <li>two of one parameter, also when both say the same;
   *   <li>one of a call that stands in the name or the value of a parameter which another sets or
   *       removes;
   *   <li>two of parameters without a name when one of them has to write the number of the other.
   *       This is met most: of <code>{{t|a|b|c}}</code> neither {@code 1} and {@code 2} nor {@code 1}
   *       and {@code 3} can be removed at once, since without {@code 1} the others are written with
   *       their numbers;
   *   <li>two that add a parameter of one name.
   * </ul>
   *
   * <p>Make such changes one after another: put one in, parse the new text, find the call in it and
   * make the next.
   *
   * @param edits changes of this page's own calls
   * @return the new text
   * @throws EditRefusedException for changes that overlap
   * @throws IllegalArgumentException for a change of another page, also of one with the same text
   */
  public String edited(Collection<Edit> edits) {
    List<ua.org.wikimedia.mediawiki4s.wikitext.Edit> all = new ArrayList<>();
    for (Edit edit : requireNonNull(edits, "edits")) {
      all.add(requireNonNull(edit, "edits").own());
    }
    return EditRefusedException.told(() -> document.edited(Scala.vector(all)));
  }

  /**
   * The same for changes that are given one after another.
   *
   * @param edits changes of this page's own calls
   * @return the new text
   * @throws EditRefusedException for changes that overlap
   * @throws IllegalArgumentException for a change of another page, as {@link #edited(Collection)}
   *     has it
   */
  public String edited(Edit... edits) {
    return edited(Arrays.asList(requireNonNull(edits, "edits")));
  }
}
