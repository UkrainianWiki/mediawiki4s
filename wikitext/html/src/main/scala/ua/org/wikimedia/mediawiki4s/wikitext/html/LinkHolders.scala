package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.{Matcher, Pattern}

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.{FileName, LinkRules, Namespace, PageTitle, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind

/** The links of a page that wait until all of them are asked about at once (`LinkHolderArray`). A
  * comment stands for each in the text: a page cannot write one.
  */
final private[html] class LinkHolders(
    site: ExpansionSite,
    rules: LinkRules,
    titles: Titles,
    source: PageSource
):

  import LinkHolders.*

  val notices: Notices = Notices(site.messages)
  private val html = LinkHtml(site, rules, titles, notices)
  private val held = mutable.ArrayBuffer.empty[Held]
  private val problems = mutable.LinkedHashSet.empty[Kind]

  /** What stands for a link to `title` with `inside` in it. */
  def add(title: Title, inside: String): String =
    held += Held(title, inside)
    s"<!--LINK'\" ${held.size - 1}-->"

  /** The pages of this wiki that the links lead to. */
  def pages: Vector[PageTitle] =
    held.iterator.map(_.title).filter(isHere).map(titles.pageTitle).toVector.distinct

  /** `text` with the words of each link in its place. */
  def words(text: String): String = replaced(text)(_.inside)

  /** `text` with its links, and what could not be told of them. */
  def filled(text: String): (String, Vector[Kind]) =
    if held.isEmpty then (text, Vector.empty)
    else
      val known = Known.ask()
      val written = replaced(text): link =>
        link.title.interwiki match
          case Some(prefix) => html.toWiki(prefix, link.title, link.inside)
          case None         => html.toPage(link.title, link.inside, known.look(link.title))
      (written, problems.toVector)

  private def replaced(text: String)(write: Held => String): String =
    if !text.contains(Start) then text
    else
      Holder
        .matcher(text)
        .replaceAll: found =>
          Matcher.quoteReplacement(write(held(found.group(1).toInt)))

  private def isHere(title: Title): Boolean =
    title.interwiki.isEmpty && !LinkHtml.isSpecial(title)

  /** What the source knows about the pages of the links. */
  final private class Known(
      linked: Map[PageTitle, LinkedPage],
      files: Map[FileName, Boolean]
  ):

    /** A page that nobody knows about is never shown as a missing one. */
    def look(title: Title): Look =
      if LinkHtml.isSpecial(title) then plain(Kind.SpecialPage(title.text.value))
      else
        val name = titles.pageTitle(title)
        linked.get(name) match
          case Some(LinkedPage.Page)     => Look.Plain
          case Some(LinkedPage.Redirect) => Look.Redirect
          case None                      => plain(Kind.PageNotKnown(name))
          case Some(LinkedPage.Missing)  => missing(title, name)

    /** A file of another wiki and a text of the software are shown without a page here. */
    private def missing(title: Title, name: PageTitle): Look =
      if title.ns == Namespace.File then
        files.get(FileName(title.text.value)) match
          case Some(true)  => Look.Plain
          case Some(false) => red()
          case None        => plain(Kind.PageNotKnown(name))
      else if title.ns == Namespace.MediaWiki then
        val key = Templates.messageKey(title.text.value)
        if site.messages.contains(key) then Look.Plain else plain(Kind.MessageNotKnown(key))
      else red()

    private def red(): Look =
      if !notices.isKnown(LinkHtml.NotThere) then
        problems += Kind.MessageNotKnown(LinkHtml.NotThere): Unit
      Look.Missing

    private def plain(problem: Kind): Look =
      problems += problem
      Look.Plain

  private object Known:
    def ask(): Known =
      val asked = pages
      val files = held.iterator
        .map(_.title)
        .filter(title => title.interwiki.isEmpty && title.ns == Namespace.File)
        .map(title => FileName(title.text.value))
        .toVector
        .distinct
      Known(
        if asked.isEmpty then Map.empty else source.linked(asked),
        if files.isEmpty then Map.empty else source.filesExist(files)
      )

private[html] object LinkHolders:

  final private case class Held(title: Title, inside: String)

  private val Start = "<!--LINK'\" "
  private val Holder = Pattern.compile(s"$Start([0-9]++)-->")
