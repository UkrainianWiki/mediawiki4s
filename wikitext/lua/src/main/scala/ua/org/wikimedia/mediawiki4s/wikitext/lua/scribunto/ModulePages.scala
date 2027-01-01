package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.ScriptPage
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaError
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.Chunk

/** The modules and their data in one expansion.
  *
  * @param read
  *   gives the module of a name and a text
  */
private[lua] final class ModulePages(
    page: ScriptPage,
    read: (String, String) => Either[LuaError, Chunk]
):
  import ModulePages.*

  private val titles = page.titles

  /** The module that `{{#invoke:name}}` calls: one with a prefix in its name is another page. */
  def called(name: String): Option[Title] =
    titles.nameOf(Module).flatMap(prefix => titles.readPlain(s"$prefix:$name"))

  /** Whether `title` is a style sheet of templates, as the extension TemplateStyles tells it. */
  def isStyles(title: Title): Boolean =
    title.interwiki.isEmpty && (title.ns == Module || title.ns == Namespace.Template) &&
      title.text.value.contains('/') && title.text.value.endsWith(".css")

  /** Whether `title` is of Lua: neither data, styles nor what tells about a module. */
  def isModule(title: Title): Boolean =
    title.interwiki.isEmpty && title.ns == Module && !title.text.value.endsWith(JsonEnd) &&
      !isStyles(title) &&
      !documentation.exists(_.matches(titles.format(title)))

  /** Whether `title` is of JSON. */
  def isJson(title: Title): Boolean =
    title.interwiki.isEmpty && title.text.value.endsWith(JsonEnd) &&
      (title.ns == Module || title.ns == Namespace.MediaWiki ||
        (title.ns == Namespace.User && title.text.value.contains('/')))

  /** The names of pages about modules, by the wiki's message, unless it is turned off. */
  private lazy val documentation: Option[Regex] =
    Option(page.message("scribunto-doc-page-name"))
      .filterNot(text => text.isEmpty || text == "-")
      .flatMap(titles.readPlain)
      .map: title =>
        titles.format(title).split("\\$1", -1).map(Pattern.quote).mkString("(.+)").r

  private val modules = mutable.HashMap.empty[String, Option[Either[LuaError, Chunk]]]

  /** The module on the page `title`, or the error in its text. */
  def module(title: Title): Option[Either[LuaError, Chunk]] =
    if !isModule(title) then None
    else
      modules.getOrElseUpdate(
        titles.format(title),
        followed(title, MostRedirects).map(read.tupled)
      )

  /** The text of the module `title`, with the name of the page that has it. */
  @tailrec
  private def followed(title: Title, redirects: Int): Option[(String, String)] =
    page.source(title) match
      case None       => None
      case Some(text) =>
        target(text).filter(_ => redirects > 0) match
          case Some(next) => followed(next, redirects - 1)
          case None       => Some(titles.format(title).replace(' ', '_') -> text)

  /** The module that `text` is only a redirect to. */
  def target(text: String): Option[Title] =
    Redirect.findFirstMatchIn(text).flatMap(found => titles.read(found.group(1))).filter(isModule)

  /** The text of the data on the page called `name`. */
  def json(name: String): Option[String] =
    titles
      .read(name)
      .filter(title => title.interwiki.isEmpty && title.ns.value >= 0)
      .flatMap(title => page.source(title).filter(_ => holdsJson(title)))
      .filterNot(isEmpty)

  private def holdsJson(title: Title): Boolean =
    isJson(title) || page.model(title) == Json

  /** What PHP takes for no text. */
  private def isEmpty(text: String): Boolean = text.isEmpty || text == "0"

private[lua] object ModulePages:

  /** The namespace that Scribunto adds. */
  val Module: Namespace = Namespace(828)

  private val JsonEnd = ".json"

  /** The content model of data. */
  private val Json = "json"
  private val MostRedirects = 2
  private val Redirect = "^return require \\[\\[(.*?)\\]\\]".r
