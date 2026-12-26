package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.Locale

import scala.jdk.CollectionConverters.*

import org.sweble.wikitext.engine.config.WikiConfig
import org.sweble.wikitext.engine.nodes.{EngPage, EngProcessedPage}
import org.sweble.wikitext.engine.{PageId, PageTitle, WtEngineImpl}
import org.sweble.wikitext.parser.nodes.{WtNode, WtTagExtension, WtTemplate, WtTemplateArgument}
import org.sweble.wikitext.parser.utils.WtRtDataPrinter

/** Reads wikitext with the [[https://github.com/sweble/sweble-wikitext Sweble parser]], into
  * Sweble's own nodes. Templates are found and not expanded, so nothing is asked of a wiki.
  *
  * Broken markup is read as the plain text that it is, with one exception of Sweble's: a
  * `<nowiki>`, `<pre>` or `<ref>` that is never closed takes the rest of the text, where a wiki
  * shows the tag as text. A text that Sweble cannot read, such as one with templates nested some
  * hundreds deep, fails with its `EngineException`.
  */
trait SwebleParser:

  /** What the parser knows of a wiki: its namespaces, interwiki prefixes and tags. It is only read
    * from, so several threads may parse with one.
    */
  def config: WikiConfig

  /** The parsed page of the name `title`; a `title` that no page can have fails with Sweble's
    * `LinkTargetException`.
    */
  def parsePage(title: String, text: String): EngProcessedPage =
    // The engine takes null for a page whose templates are not expanded.
    WtEngineImpl(config).postprocess(
      pageId(title),
      text,
      null // scalafix:ok DisableSyntax.null
    )

  /** The parsed page, for a text whose page does not matter. */
  def parsePage(text: String): EngPage = parsePage(SwebleParser.SomeTitle, text).getPage

  /** What `pf` gives for the first node it is defined at, `node` itself and those at any depth in
    * it looked at in the order of the text.
    */
  def findNode[T](node: WtNode)(pf: PartialFunction[WtNode, T]): Option[T] =
    nodes(node).collectFirst(pf)

  /** What `pf` gives for each node it is defined at, in the order of the text; one inside another
    * that was taken is taken too.
    */
  def collectNodes[T](node: WtNode)(pf: PartialFunction[WtNode, T]): Vector[T] =
    nodes(node).collect(pf).toVector

  /** `node` and every node in it, in the order of the text. The links and the other markup in the
    * value of a template's parameter are not among them: Sweble keeps those as plain text, which
    * [[nodesWithValues]] reads too.
    */
  def nodes(node: WtNode): Iterator[WtNode] =
    Iterator.single(node) ++ children(node).flatMap(nodes)

  /** `node` and the nodes in it, in the order of the text, with what Sweble keeps as plain text
    * parsed as a text of its own, at any depth: the value of each template's parameter, and what a
    * `<ref>` or a `<poem>` holds. The nodes of such a text belong to it and not to the page of
    * `node`, and Sweble's nodes for the parameter itself are left out. The markup in the default of
    * a `{{{parameter}}}` stays plain text, as [[nodes]] has it. The parsing goes on as the iterator
    * is read.
    */
  def nodesWithValues(node: WtNode): Iterator[WtNode] =
    Iterator.single(node) ++ (node match
      case template: WtTemplate =>
        nodesWithValues(template.getName) ++ arguments(template).flatMap { argument =>
          val name =
            if argument.hasName then children(argument.getName).flatMap(nodesWithValues)
            else Iterator.empty
          name ++ nodesWithValues(parsePage(getText(argument.getValue)))
        }
      case tag: WtTagExtension
          if tag.hasBody && SwebleParser.WikitextTags(tag.getName.toLowerCase(Locale.ROOT)) =>
        nodesWithValues(parsePage(tag.getBody.getContent))
      case other => children(other).flatMap(nodesWithValues))

  /** The wikitext of a node. */
  def getText(node: WtNode): String = WtRtDataPrinter.print(node)

  /** The parameters of a call, in the order of the page. */
  protected def arguments(template: WtTemplate): Iterator[WtTemplateArgument] =
    children(template.getArgs).collect { case argument: WtTemplateArgument => argument }

  private def children(node: WtNode): Iterator[WtNode] = node.asScala.iterator

  private def pageId(title: String): PageId =
    PageId(PageTitle.make(config, title), SwebleParser.NoRevision)

object SwebleParser:

  /** The name of a page whose name does not matter. */
  private val SomeTitle = "Some title"
  private val NoRevision = -1L

  /** The tags whose content a wiki reads as wikitext and Sweble as plain text. */
  private val WikitextTags = Set("ref", "poem")
