package ua.org.wikimedia.mediawiki4s.wikitext.suites

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.wikitext.*

import Differences.Piece
import SwebleTree.{Text, Tree, all, child, listed}

/** The tests of Sweble's parser that print the tree of a text after its last step. */
object SwebleSuite:

  /** A case is named by the path of its tree, `nopkg-basic/pp-template`, without the folder that
    * all have in common. The whole pages of [[RealPages]], whose files are called after pages and
    * people, have a number instead, `nopkg-complex/page-1` the first by its name.
    */
  final case class Case(name: String, input: String, printed: String):
    lazy val tree: Tree = SwebleTree.read(printed)

  private val RealPages = "nopkg-complex"
  private val TreePath = """(.+)/after-postprocessing\.ast/(.+)\.ast""".r
  private val InputPath = """(.+/(?:input\.)?wikitext)/(.+)\.wikitext(\.disabled)?""".r

  /** The cases, and the names of those that the suite itself has switched off, by the name of their
    * input. Sweble's tests read a text with `\r\n` as with `\n`, as MediaWiki does when it is
    * saved.
    */
  def cases(files: Map[String, Array[Byte]]): (Vector[Case], Vector[String]) =
    val names = Names(files.keySet)
    files.keys.toVector.sorted
      .collect { case path @ TreePath(set, file) => (path, set, file) }
      .partitionMap: (path, set, file) =>
        val name = s"$set/${names.of(set, file)}"
        val input = s"$set/input.wikitext/$file.wikitext"
        files.get(input) match
          case Some(bytes) =>
            Left(Case(name, textOf(bytes).replace("\r\n", "\n"), textOf(files(path))))
          case None =>
            require(files.contains(s"$input.disabled"), s"$name has no input")
            Right(name)

  /** Every wikitext that the suite reads, those of its other tests too, by its path, in which a
    * real page has the name of its case.
    */
  def inputs(files: Map[String, Array[Byte]]): Map[String, String] =
    val names = Names(files.keySet)
    files.collect:
      case (InputPath(folder, file, disabled), bytes) =>
        s"$folder/${names.of(folder.takeWhile(_ != '/'), file)}${Option(disabled).mkString}" ->
          textOf(bytes)

  /** Names for the files at `paths` that name nobody. */
  private final class Names(paths: Set[String]):

    private val pages = paths.toVector
      .collect:
        case TreePath(RealPages, file)                                       => file
        case InputPath(folder, file, _) if folder.startsWith(s"$RealPages/") => file
      .distinct
      .sorted

    def of(set: String, file: String): String =
      if set == RealPages then s"page-${pages.indexOf(file) + 1}" else file

  private def textOf(bytes: Array[Byte]): String = String(bytes, UTF_8)

  // The comparison

  /** What a tree has. The text of a name, a target or a value that is not plain is not told, and of
    * a link that Sweble cut in two to close a tag before it the second half is left out.
    */
  def pieces(tree: Tree): Pieces =
    val nodes = tree.all.filterNot(isSecondHalf)
    val options = nodes.filter(_.kind == "WtLinkOptionLinkTarget").flatMap(_.all)
    def all(kinds: String*): Vector[Tree] = nodes.filter(it => kinds.contains(it.kind))
    Map(
      "templates" -> all("WtTemplate").flatMap(call =>
        Piece("name", plainText(call.child("name"))) +: call.child("args").toVector.flatMap(values)
      ),
      "parameters" -> all("WtTemplateParameter").map(it =>
        Piece("name", plainText(it.child("name")))
      ),
      "headings" -> all("WtSection").map(it =>
        Piece("level", it.child("level").collect { case SwebleTree.Word(level) => level })
      ),
      "links" -> all("WtInternalLink", "WtImageLink", "WtRedirect").map(it =>
        Piece("target", plainText(it.child("target")))
      ),
      "tags" -> all("WtTagExtension").map(it =>
        Piece("tag", it.child("name").collect { case Text(name) => name })
      ),
      "addresses" -> nodes
        .filter(it => it.kind == "WtUrl" && !options.contains(it))
        .map(it => Piece("address", addressOf(it))),
      "elements" -> all("WtXmlElement").flatMap(elementOf(_).pieces),
      "emphasis" -> all("WtItalics", "WtBold").map(it =>
        Constructs.Emphasised(it.kind == "WtBold", plainText(Some(it))).piece
      )
    )

  private def elementOf(tree: Tree): Constructs.HtmlElement =
    val attributes = tree.child("xmlAttributes").toVector.collect { case it: Tree => it }
    Constructs.HtmlElement(
      tree.child("name").collect { case Text(name) => name.toLowerCase(Locale.ROOT) }.mkString,
      attributes
        .flatMap(_.listed)
        .collect { case it: Tree if it.kind == "WtXmlAttribute" => it }
        .map: it =>
          plainText(it.child("name")).mkString.toLowerCase(Locale.ROOT) ->
            // Sweble keeps the blanks that MediaWiki takes out.
            plainText(it.child("value")).map(_.trim.replaceAll("\\s+", " "))
    )

  private def addressOf(url: Tree): Option[String] =
    for
      case SwebleTree.Text(path) <- url.child("path")
      protocol = url.child("protocol").collect { case Text(name) if name.nonEmpty => s"$name:" }
    yield protocol.getOrElse("") + path

  private def values(arguments: SwebleTree): Vector[Piece] = arguments match
    case list: Tree =>
      list.listed
        .collect { case it: Tree => it }
        .flatMap: argument =>
          val name = argument.child("name").collect { case it: Tree => it }
          name.map(it => Piece("argument", plainText(Some(it)))).toVector :+
            Piece("value", plainText(argument.child("value")))
    case _ => Vector.empty

  /** What the parser reads, but for what Sweble leaves as text: what stands in an extension's tag,
    * and links and headings in a call.
    */
  def pieces(page: Document): Pieces =
    val nodes = outside(page.all.toVector) { case Node.Extension(_, _, Some(content), _) =>
      content
    }
    val unread = page.all
      .collect:
        case Node.Extension(_, _, Some(content), _) => content
        case node: (Node.Template | Node.Parameter) => node.span
      .toVector
    val outsideCalls = outside(nodes):
      case Node.Template(span, _, _)  => Span(span.start + 1, span.end)
      case Node.Parameter(span, _, _) => Span(span.start + 1, span.end)
    Map(
      "templates" -> nodes
        .collect { case it: Node.Template => it }
        .flatMap(call =>
          Piece("name", page.kept(call.name)) +: call.arguments.flatMap(argument =>
            argument.name.map(name => Piece("argument", page.kept(name))).toVector :+
              Piece("value", page.kept(argument.value))
          )
        ),
      "parameters" -> nodes.collect { case it: Node.Parameter =>
        Piece("name", page.kept(it.name))
      },
      "headings" -> outsideCalls.collect { case it: Node.Heading =>
        Piece("level", it.level.toString)
      },
      "links" -> outsideCalls.collect { case it: Node.Link =>
        Piece("target", page.kept(it.target))
      },
      "tags" -> nodes.collect { case Node.Extension(_, tag, _, _) => Piece("tag", tag) },
      "addresses" -> page.webLinks
        .filterNot(link =>
          unread.exists(it => it.start <= link.span.start && link.span.end <= it.end)
        )
        .map(link => Piece("address", page.text(link.address))),
      "elements" -> page.tags
        .filterNot(tag =>
          tag.isEnd || unread.exists(it => it.start <= tag.span.start && tag.span.end <= it.end)
        )
        .flatMap(Constructs.HtmlElement.of(_).pieces),
      "emphasis" -> page.emphasis
        .filterNot(one => unread.exists(it => it.start <= one.span.start && one.span.end <= it.end))
        .flatMap(Constructs.Emphasised.of(page, _).map(_.piece))
    )

  /** The nodes that are in none of the spans that `left` tells. */
  private def outside(nodes: Vector[Node])(left: PartialFunction[Node, Span]): Vector[Node] =
    val spans = nodes.collect(left)
    nodes.filterNot(node =>
      spans.exists(it => it.start <= node.span.start && node.span.end <= it.end)
    )

  /** The target of the half that Sweble made has a list of source pieces with nothing in it. */
  private def isSecondHalf(tree: Tree): Boolean =
    tree
      .child("target")
      .exists:
        case target: Tree => target.child("rtd").contains(Tree("RTD", Vector.empty))
        case _            => false

  /** The text of a list of nothing but texts and comments, `None` for any other. */
  private def plainText(list: Option[SwebleTree]): Option[String] =
    list
      .collect { case it: Tree => it.listed.map(plainTextOf) }
      .filter(_.forall(_.isDefined))
      .map(_.flatten.mkString)

  private def plainTextOf(node: SwebleTree): Option[String] = node match
    case Text(text)              => Some(text)
    case Tree("WtXmlComment", _) => Some("")
    case it @ Tree("WtText", _)  => it.child("content").collect { case Text(text) => text }
    case _                       => None

  // The stages

  /** The last stage that reads what the tree has, `None` when the parser reads all of it but what
    * no stage reads.
    */
  def stage(tree: Tree): Option[Int] =
    val ofExtensions = tree.all.filter(_.kind == "WtTagExtension").flatMap(_.all).toSet
    tree.all
      .filter(it => !it.kind.startsWith("WtXmlAttribute") || ofExtensions(it))
      .flatMap(it => StageOf.get(it.kind))
      .maxOption

  /** The kinds of which neither a stage nor this comparison knows anything. */
  def unknown(tree: Tree): Vector[String] =
    tree.all.map(_.kind).filterNot(kind => StageOf.contains(kind) || ReadNow(kind) || NotRead(kind))

  private def words(list: String): Vector[String] = list.stripMargin.split("\\s+").toVector

  private val StageOf: Map[String, Int] =
    words(
      """WtXmlAttribute WtXmlAttributeGarbage WtXmlEntityRef WtXmlCharRef"""
    ).map(_ -> 2).toMap ++
      words(
        """WtTable WtTableRow WtTableCell WtTableHeader WtTableCaption WtTableImplicitTableBody
          |WtUnorderedList WtOrderedList WtListItem WtDefinitionList WtDefinitionListTerm
          |WtDefinitionListDef WtHorizontalRule WtSemiPre"""
      ).map(_ -> 3)

  /** Nodes that are read already, and those that only hold others. */
  private val ReadNow: Set[String] = words(
    """WtParsedWikitextPage RTD C WtBody WtName WtValue WtText WtXmlAttributes
      |WtTemplate WtTemplateArguments WtTemplateArgument WtTemplateParameter WtSection WtHeading
      |WtInternalLink WtImageLink WtPageName WtLinkTarget WtLinkTitle WtLinkOptions
      |WtLinkOptionKeyword WtLinkOptionResize WtLinkOptionAltText WtLinkOptionLinkTarget
      |WtLinkOptionGarbage WtRedirect WtXmlElement WtXmlEndTag WtUrl WtExternalLink WtBold WtItalics
      |WtTagExtension WtTagExtensionBody WtXmlComment WtIgnored"""
  ).toSet

  /** What no stage reads: paragraphs are not a goal, and the variants of a language, behaviour
    * switches and signatures are text.
    */
  private val NotRead: Set[String] = words(
    """WtParagraph WtNewline WtLctRule WtLctRules WtLctRuleConv WtLctRuleText WtLctRuleGarbage
      |WtLctVarConv WtLctFlags WtPageSwitch WtSignature WtIllegalCodePoint"""
  ).toSet
