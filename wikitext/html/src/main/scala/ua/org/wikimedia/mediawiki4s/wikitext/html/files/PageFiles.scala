package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{FileAnswer, PageSource, Titles, ToldFile, Used}

/** What the source knows of the files of a page.
  *
  * @param before
  *   what calls were told while the page was expanded: those files are not asked about again, and
  *   those that are there and that modules asked about are the page's too, by the names under which
  *   they lie
  */
final private[html] class PageFiles(
    source: PageSource,
    titles: Titles,
    before: Vector[ToldFile]
):

  private val answers = mutable.HashMap.from[FileName, Option[FileAnswer]](
    before.map(one => one.name -> Some(one.answer))
  )
  private val met = mutable.LinkedHashSet.from(
    before.collect { case ToldFile(_, FileAnswer.Found(facts), true) => facts.name }
  )
  private val asked = mutable.LinkedHashSet.empty[FileName]

  /** The files that the page shows or leads to, each once: those of `before` first, then a redirect
    * before its target.
    */
  def shown: Vector[FileName] = met.toVector

  /** What `read` gives, whose files do not count among those of the page. */
  def apart[A](read: => A): A =
    val size = met.size
    val made = read
    met.drop(size).foreach(met.remove)
    made

  /** Asks about `names` in one question. */
  def ask(names: Vector[FileName]): Unit =
    val unknown = names.distinct.filterNot(answers.contains)
    if unknown.nonEmpty then
      val found = source.files(unknown)
      answers ++= unknown.map(name => name -> found.get(name))

  /** The answer about `name`, which the page shows; `None` when nobody knows the file. */
  def show(name: FileName): Option[FileAnswer] =
    met += name
    val answer = of(name)
    answer.foreach:
      case FileAnswer.Found(facts) => met += facts.name
      case FileAnswer.Missing      => ()
    answer

  /** Counts `name` among the page's files, which asks nothing about it. */
  def record(name: FileName): Unit = met += name: Unit

  /** The answer about `name`, asked for now when it was not before. */
  def of(name: FileName): Option[FileAnswer] =
    asked += name
    ask(Vector(name))
    answers(name)

  /** `used` and what the source was asked for the files. */
  def withUsed(used: Used): Used =
    val unknown = asked.filter(answers(_).isEmpty)
    used.copy(
      askedFor = used.askedFor ++ asked.map(PageFiles.titleOf(_, titles)),
      notKnown = used.notKnown ++ unknown.map(PageFiles.titleOf(_, titles))
    )

private[html] object PageFiles:

  /** By what a file is told in [[Used]]: not by its page, which may be on another wiki. */
  def titleOf(file: FileName, titles: Titles): PageTitle =
    titles.pageTitle(Title(Namespace.Media, TitleText(file.value)))
