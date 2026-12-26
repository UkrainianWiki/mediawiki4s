package ua.org.wikimedia.mediawiki4s.wikitext.suites

import java.nio.charset.StandardCharsets.UTF_8

import ua.org.wikimedia.mediawiki4s.wikitext.*

import SwebleTree.{Text, Tree, all, child, listed}

/** The tests of Sweble's parser that print the tree of a text after its last step. */
object SwebleSuite:

  /** A case is named by the path of its tree, `nopkg-basic/pp-template`, without the folder that
    * all have in common. The whole pages of [[RealPages]], whose files are called after pages and
    * people, have a number instead, `nopkg-complex/page-1` the first by its path.
    */
  final case class Case(name: String, input: String, printed: String):
    lazy val tree: Tree = SwebleTree.read(printed)

  private val RealPages = "nopkg-complex"
  private val TreePath = """(.+)/after-postprocessing\.ast/(.+)\.ast""".r

  /** The cases, and the names of those that the suite itself has switched off, by the name of their
    * input.
    */
  def cases(files: Map[String, Array[Byte]]): (Vector[Case], Vector[String]) =
    val trees = files.keys.toVector.sorted.collect { case path @ TreePath(set, _) => set -> path }
    val pages = trees.collect { case (RealPages, path) => path }
    trees.partitionMap: (set, path) =>
      val file = path.split('/').last.stripSuffix(".ast")
      val name =
        if set == RealPages then s"$set/page-${pages.indexOf(path) + 1}" else s"$set/$file"
      val input = s"$set/input.wikitext/$file.wikitext"
      files.get(input) match
        case Some(bytes) => Left(Case(name, textOf(bytes), textOf(files(path))))
        case None        =>
          require(files.contains(s"$input.disabled"), s"$name has no input")
          Right(name)

  /** Every wikitext that the suite reads, by its path, those of its other tests too. */
  def inputs(files: Map[String, Array[Byte]]): Map[String, String] =
    files.collect:
      case (path, bytes) if InputPath.matches(path) => path -> textOf(bytes)

  private val InputPath = """.+/(?:input\.)?wikitext/.+\.wikitext(?:\.disabled)?""".r

  private def textOf(bytes: Array[Byte]): String = String(bytes, UTF_8)

  // The comparison

  /** The kinds in which the two differ, each kind compared in the order of the text. Of Sweble's
    * trees these are not compared:
    *   - a name, a target or a value that is not plain text;
    *   - what stands in an extension's tag, and links and headings in a call, since Sweble leaves
    *     them as text;
    *   - the second half of a link that Sweble cut in two to close a tag before it.
    */
  def differences(tree: Tree, page: Document): Vector[String] =
    val nodes = tree.all.filterNot(isSecondHalf)
    val ours = outside(page.all.toVector) { case Node.Extension(_, _, Some(content), _) => content }
    val oursOutsideCalls = outside(ours):
      case Node.Template(span, _, _)  => Span(span.start + 1, span.end)
      case Node.Parameter(span, _, _) => Span(span.start + 1, span.end)
    def theirs(kinds: String*): Vector[Tree] = nodes.filter(it => kinds.contains(it.kind))
    Vector(
      "templates" -> agree(theirs("WtTemplate"), ours.collect { case it: Node.Template => it })(
        isSameCall(page)
      ),
      "parameters" -> agree(
        theirs("WtTemplateParameter"),
        ours.collect { case it: Node.Parameter => it.name }
      )((their, our) => isSameText(their.child("name"), our, page)),
      "headings" -> agree(
        theirs("WtSection"),
        oursOutsideCalls.collect { case it: Node.Heading => it.level }
      )((their, level) => their.child("level").contains(SwebleTree.Word(level.toString))),
      "links" -> agree(
        theirs("WtInternalLink", "WtImageLink", "WtRedirect"),
        oursOutsideCalls.collect { case it: Node.Link => it.target }
      )((their, our) => isSameText(their.child("target"), our, page)),
      "tags" -> agree(
        theirs("WtTagExtension"),
        ours.collect { case Node.Extension(_, tag, _, _) => tag }
      )((their, tag) => their.child("name").contains(Text(tag)))
    ).collect { case (kind, false) => kind }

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

  private def agree[A, B](theirs: Vector[A], ours: Vector[B])(same: (A, B) => Boolean): Boolean =
    theirs.size == ours.size && theirs.zip(ours).forall(same(_, _))

  private def isSameCall(page: Document)(theirs: Tree, ours: Node.Template): Boolean =
    val arguments = theirs.child("args").collect { case it: Tree => it.listed }
    isSameText(theirs.child("name"), ours.name, page) &&
    agree(arguments.toVector.flatten.collect { case it: Tree => it }, ours.arguments):
      (their, our) =>
        (their.child("name"), our.name) match
          case (Some(name: Tree), Some(part)) =>
            isSameText(Some(name), part, page) && isSameText(their.child("value"), our.value, page)
          case (Some(_: Tree), None) | (_, Some(_)) => false
          case (_, None) => isSameText(their.child("value"), our.value, page)

  private def isSameText(theirs: Option[SwebleTree], ours: Part, page: Document): Boolean =
    theirs.exists:
      case it: Tree => plainText(it).forall(_ == page.kept(ours))
      case _        => false

  /** The text of a list of nothing but texts and comments, `None` for any other. */
  private def plainText(tree: Tree): Option[String] =
    val texts = tree.listed.map:
      case Text(text)              => Some(text)
      case Tree("WtXmlComment", _) => Some("")
      case it @ Tree("WtText", _)  => it.child("content").collect { case Text(text) => text }
      case _                       => None
    Option.when(texts.forall(_.isDefined))(texts.flatten.mkString)

  // The stages

  /** The last stage that reads what the tree has, `None` when the parser reads all of it but what
    * no stage reads.
    */
  def stage(tree: Tree): Option[Int] = tree.all.flatMap(it => StageOf.get(it.kind)).maxOption

  /** The kinds of which neither a stage nor this comparison knows anything. */
  def unknown(tree: Tree): Vector[String] =
    tree.all.map(_.kind).filterNot(kind => StageOf.contains(kind) || ReadNow(kind) || NotRead(kind))

  private def words(list: String): Vector[String] = list.stripMargin.split("\\s+").toVector

  private val StageOf: Map[String, Int] =
    words(
      """WtXmlElement WtXmlEndTag WtXmlAttribute WtXmlAttributeGarbage WtXmlEntityRef WtXmlCharRef
        |WtBold WtItalics WtUrl WtExternalLink"""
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
      |WtLinkOptionGarbage WtRedirect WtTagExtension WtTagExtensionBody WtXmlComment WtIgnored"""
  ).toSet

  /** What no stage reads: paragraphs are not a goal, and the variants of a language, behaviour
    * switches and signatures are text.
    */
  private val NotRead: Set[String] = words(
    """WtParagraph WtNewline WtLctRule WtLctRules WtLctRuleConv WtLctRuleText WtLctRuleGarbage
      |WtLctVarConv WtLctFlags WtPageSwitch WtSignature WtIllegalCodePoint"""
  ).toSet
