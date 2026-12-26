package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.title.{
  Namespace,
  NamespaceInfo,
  PageTitle,
  SiteInfo,
  TitleCodec
}
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Node, TemplateCall, WikiSyntax, Wikitext}

/** The account that a file's description page names as its author. */
object AuthorField:

  /** The account of the first user link or user template in the `author` parameter of the page's
    * first `{{Information}}`; `None` when there is no such parameter or it names no account.
    *
    * A link may lead to a subpage or to another wiki (`[[:de:Benutzer:…]]`). A user page
    * transcluded as a credit (`{{User:…/Credit}}`) names its user. `userOf` gives the account whose
    * page a link's target, or a template's name, is: only the wikis know what they call those
    * pages. It is asked of one target after another, up to the first that is one.
    */
  def account(wikitext: String)(userOf: String => Option[String]): Option[String] =
    mentions(wikitext).flatMap(accountOf(_, userOf)).nextOption()

  /** What may name an account: the target of a link, or a call of a template. */
  private type Mention = String | TemplateCall

  private val Author = "author"
  private val Information = "Information"

  /** The parameter by its name in any case, as Commons reads it. */
  private def author(wikitext: String): Option[String] =
    parse(wikitext).templates(Information).headOption.flatMap { call =>
      call.values.toVector.collect {
        case (name, value) if name.toLowerCase(Locale.ROOT) == Author => value
      }.lastOption
    }

  /** Those of the author's text, in its order. */
  private def mentions(wikitext: String): Iterator[Mention] =
    author(wikitext).iterator.flatMap { text =>
      val page = parse(text)
      val targets = page.links.map(link => link.span.start -> targetOf(page, link))
      val calls = page.templates.map(call => call.node.span.start -> call)
      (targets ++ calls).sortBy((start, _) => start).map((_, mention) => mention)
    }

  /** The target without what the wiki removes from it. */
  private def targetOf(page: Document, link: Node.Link): String =
    link.target.nodes.map {
      case _: (Node.Comment | Node.Ignored) => ""
      case node                             => page.text(node.span)
    }.mkString

  private def accountOf(mention: Mention, userOf: String => Option[String]): Option[String] =
    mention match
      case call: TemplateCall if call.title.exists(UserTemplates) =>
        call.value("1").map(_.takeWhile(!Markup(_))).flatMap(AccountName.normal)
      case call: TemplateCall => userOf(call.name)
      case target: String     => userOf(target.trim)

  /** What no account's name has: where it begins, a user template's argument stops being a name. A
    * link or a template in it is a mention of its own.
    */
  private val Markup = "[]{}|<>".toSet

  /** The templates of Commons whose first argument is an account's name. */
  private val UserTemplates =
    Set("U", "Ul", "User", "User2", "User at project").map(name => PageTitle(s"Template:$name"))

  private def parse(wikitext: String): Document = Wikitext.parse(wikitext, Commons)

  /** The syntax of Commons, whose namespaces have their English names and which reads `Image:` as
    * `File:`. What the wikis call their user pages is not in it: `userOf` knows that.
    */
  private val Commons: WikiSyntax =
    val namespaces = Namespace.CanonicalNames.toVector.map((id, name) =>
      NamespaceInfo(id, name, Some(name), NamespaceInfo.Case.FirstLetter)
    )
    WikiSyntax.wikimedia(
      TitleCodec(namespaces, Vector(SiteInfo.NamespaceAlias(Namespace.File, "Image")))
    )
