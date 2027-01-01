package ua.org.wikimedia.mediawiki4s.bots.topics.project

import java.io.{BufferedReader, BufferedWriter, IOException, InputStreamReader, OutputStreamWriter}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardOpenOption.{CREATE_NEW, WRITE}
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.util.{Try, Using}

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Replacement
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The file a [[TheirProject]] is kept in, gzip TSV:
  *
  * {{{
  * mediawiki4s-project	1	{wiki}	{project}	{date}	{source}
  * {title}	{item}	{quality}	{importance}
  * end	{articles}
  * }}}
  *
  * with a line for each article, by title, and an empty cell for what there is not. The last line
  * counts the articles, so a file cut short is noticed.
  */
private[topics] object TheirProjectFile:

  private val Magic = "mediawiki4s-project"

  /** Raised when the layout changes. */
  private val Version = "1"
  private val End = "end"
  private val Tab = "\t"

  def write(project: TheirProject, file: Path): Unit =
    Files.createDirectories(file.toAbsolutePath.getParent): Unit
    Replacement.whole(file) { part =>
      val stream = GZIPOutputStream(Files.newOutputStream(part, CREATE_NEW, WRITE))
      Using.resource(BufferedWriter(OutputStreamWriter(stream, UTF_8))) { out =>
        lines(project).foreach { cells =>
          out.write(cells.map(cell).mkString(Tab))
          out.write('\n')
        }
      }
    }

  /** The words are another wiki's: a tab or a line's end in one would break the file. */
  private def cell(text: String): String =
    text.map(char => if Character.isISOControl(char) then ' ' else char)

  private def lines(project: TheirProject): Vector[Vector[String]] =
    val name = project.name
    val head =
      Vector(Magic, Version, name.wiki, name.project, project.date.toString, project.source)
    val rows = project.articles.sortBy(_.title.value).map { article =>
      Vector(
        article.title.value,
        article.item.fold("")(_.text),
        article.quality.getOrElse(""),
        article.importance.getOrElse("")
      )
    }
    (head +: rows) :+ Vector(End, rows.size.toString)

  def read(file: Path): Option[TheirProject] =
    if !Files.isRegularFile(file) then None
    else
      try
        Using.resource(Files.newInputStream(file)) { stored =>
          // The gzip stream reads its header when it is made: one that is no gzip fails here.
          Using.resource(BufferedReader(InputStreamReader(GZIPInputStream(stored), UTF_8))) { in =>
            val all = Iterator.continually(Option(in.readLine())).takeWhile(_.isDefined).flatten
            project(all.map(_.split(Tab, -1).toVector).toVector)
          }
        }
      catch case _: IOException => None

  private def project(lines: Vector[Vector[String]]): Option[TheirProject] =
    (lines.headOption, lines.lastOption) match
      case (
            Some(Vector(Magic, Version, wiki, name, date, source)),
            Some(Vector(End, count))
          ) =>
        val rows = lines.drop(1).dropRight(1)
        for
          day <- Try(LocalDate.parse(date)).toOption
          articles = rows.flatMap(article)
          if articles.size == rows.size && count == rows.size.toString
        yield TheirProject(ProjectName(wiki, name), day, source, articles)
      case _ => None

  private def article(cells: Vector[String]): Option[TheirArticle] =
    def word(text: String) = Option.when(text.nonEmpty)(text)
    cells match
      case Vector(title, item, quality, importance) =>
        val found = word(item).map(ItemId.parse)
        Option.unless(title.isEmpty || found.contains(None))(
          TheirArticle(PageTitle(title), found.flatten, word(quality), word(importance))
        )
      case _ => None
