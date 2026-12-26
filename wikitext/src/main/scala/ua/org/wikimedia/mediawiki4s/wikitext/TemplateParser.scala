package ua.org.wikimedia.mediawiki4s.wikitext

import scala.collection.immutable.VectorMap

import org.sweble.wikitext.engine.config.WikiConfig
import org.sweble.wikitext.engine.utils.DefaultConfigEnWp
import org.sweble.wikitext.parser.nodes.{WtNode, WtTemplate}

/** The templates that a wikitext calls, in the order of the text, those inside other templates'
  * parameters and in a `<ref>` too: every one that [[SwebleParser.nodesWithValues]] reads. Names
  * are compared as the wiki does ([[TemplateName.canonical]]).
  *
  * A parser function reads as a call too, its first argument in the name: `{{#if:x|y}}` is the
  * template `#if:x`.
  */
object TemplateParser extends SwebleParser:

  /** The namespaces, prefixes and tags of the English Wikipedia, as Sweble has them. */
  val config: WikiConfig = DefaultConfigEnWp.generate

  /** The first call in a page. */
  def getTemplate(page: WtNode): Option[Template] = templates(page).nextOption()

  /** The first call of a template in a page. */
  def getTemplate(page: WtNode, templateName: String): Option[Template] =
    templates(page).find(_.isNamed(templateName))

  /** Every call of a template in a page. */
  def collectTemplates(page: WtNode, templateName: String): Vector[Template] =
    templates(page).filter(_.isNamed(templateName)).toVector

  /** Those of `names`, written as given, that a page calls. */
  def collectTemplateNames(page: WtNode, names: Set[String]): Set[String] =
    val called = templates(page).map(call => TemplateName.canonical(call.templateName)).toSet
    names.filter(name => called(TemplateName.canonical(name)))

  /** The first call in a text. */
  def parseOne(wikitext: String): Option[Template] = getTemplate(parsePage(wikitext))

  /** The first call of a template in a text. */
  def parseOne(wikitext: String, templateName: String): Option[Template] =
    getTemplate(parsePage(wikitext), templateName)

  /** Every call of a template in a text. */
  def parse(wikitext: String, templateName: String): Vector[Template] =
    collectTemplates(parsePage(wikitext), templateName)

  /** The call that one of Sweble's nodes is. */
  def nodeToTemplate(node: WtTemplate): Template =
    // A parameter without a name is numbered among those without one, as on the wiki.
    val numbers = Iterator.from(1)
    val params = arguments(node).map { argument =>
      val name =
        if argument.hasName then plain(argument.getName) else numbers.next().toString
      name -> plain(argument.getValue)
    }
    Template(plain(node.getName), params.to(VectorMap))

  /** The wikitext of a part of a call, without comments and the blanks around it. */
  private def plain(node: WtNode): String = Comments.dropped(getText(node)).trim

  private def templates(page: WtNode): Iterator[Template] =
    nodesWithValues(page).collect { case call: WtTemplate => nodeToTemplate(call) }
