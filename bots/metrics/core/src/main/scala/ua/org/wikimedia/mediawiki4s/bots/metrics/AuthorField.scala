package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.util.Locale

import org.sweble.wikitext.engine.EngineException
import org.sweble.wikitext.parser.nodes.{WtInternalLink, WtTemplate}
import ua.org.wikimedia.mediawiki4s.wikitext.{Template, TemplateName, TemplateParser}

/** The account that a file's description page names as its author. */
object AuthorField:

  /** The account of the first user link or user template in the `author` parameter of the page's
    * first `{{Information}}`; `None` when there is no such parameter or it names no account, and
    * for a page that the parser cannot read.
    *
    * A link may lead to a subpage or to another wiki (`[[:de:Benutzer:…]]`). A user page
    * transcluded as a credit (`{{User:…/Credit}}`) names its user. `userOf` gives the account whose
    * page a link's target, or a template's name, is: only the wikis know what they call those
    * pages. It is asked of one target after another, up to the first that is one.
    */
  def account(wikitext: String)(userOf: String => Option[String]): Option[String] =
    mentions(wikitext).iterator.flatMap(accountOf(_, userOf)).nextOption()

  /** What may name an account: the target of a link, or a call of a template. */
  private type Mention = String | Template

  private val Author = "author"
  private val Information = "Information"

  /** The parameter by its name in any case, as Commons reads it. */
  private def author(wikitext: String): Option[String] =
    TemplateParser.parseOne(wikitext, Information).flatMap { call =>
      call.params.toVector.collect {
        case (name, value) if name.toLowerCase(Locale.ROOT) == Author => value
      }.lastOption
    }

  /** Those of the author's text, in its order. */
  private def mentions(wikitext: String): Vector[Mention] =
    try
      author(wikitext).toVector.flatMap { text =>
        TemplateParser.nodesWithValues(TemplateParser.parsePage(text)).collect {
          case link: WtInternalLink => TemplateParser.getText(link.getTarget)
          case call: WtTemplate     => TemplateParser.nodeToTemplate(call)
        }
      }
    catch case _: EngineException => Vector.empty

  private def accountOf(mention: Mention, userOf: String => Option[String]): Option[String] =
    mention match
      case call: Template if UserTemplates(TemplateName.canonical(call.templateName)) =>
        call.getParamOpt("1").map(_.takeWhile(!Markup(_))).flatMap(AccountName.normal)
      case call: Template => userOf(oneLine(call.templateName))
      case target: String => userOf(oneLine(target))

  /** A target or a template's name may stand on lines of its own. */
  private def oneLine(target: String): String = Blanks.replaceAllIn(target, " ").trim

  private val Blanks = """\s+""".r

  /** What no account's name has: where it begins, a user template's argument stops being a name. A
    * link or a template in it is a mention of its own.
    */
  private val Markup = "[]{}|<>".toSet

  /** The templates of Commons whose first argument is an account's name. */
  private val UserTemplates =
    Set("U", "Ul", "User", "User2", "User at project")
