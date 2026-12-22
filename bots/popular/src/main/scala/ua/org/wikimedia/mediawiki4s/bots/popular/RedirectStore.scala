package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.{
  BufferedOutputStream,
  BufferedReader,
  IOException,
  InputStreamReader,
  OutputStream,
  OutputStreamWriter
}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}
import java.time.format.DateTimeParseException
import java.time.{Duration, Instant}
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.annotation.tailrec
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.id.PageId

/** A wiki's redirects ([[RedirectTargets]]) and the titles resolved from them, kept for a day in
  * `folder`, one pair of files per wiki.
  *
  * `{wiki}.redirects.tsv.gz` holds a header (the format, the wiki and the instant the redirects
  * were read), one `{id}\t{target}` line per redirect in the order of the ids, and an end mark with
  * their count, so that a file cut short is noticed. `{wiki}.targets.tsv.gz` holds the targets
  * resolved to articles for that list (the header names the instant of the list): a
  * `{title}\t{id}\t{article}` line per title that leads to an article, a `{title}` line per title
  * that leads to none, and the end mark. A title holds no tab and no line break (MediaWiki refuses
  * them). Each file is written to a partial file and moved into place, so it is there whole or not
  * at all; one that does not read whole, of another format or of another wiki is as good as none.
  */
final class RedirectStore(folder: Path):
  import RedirectStore.*

  /** The redirects kept for `wiki`, when they were read less than [[MaxAge]] before `now`. */
  def loadRedirects(wiki: String, now: Instant): Option[RedirectTargets] =
    read(redirectsPath(wiki), RedirectsKind, wiki) { (readAt, lines) =>
      Option.when(!readAt.isAfter(now) && now.isBefore(readAt.plus(MaxAge))) {
        val builder = RedirectTargets.builder(readAt)
        lines.foreach { line =>
          val (id, target) = split(line)
          builder.add(PageId(id.toLong), target)
        }
        builder.result()
      }
    }.flatten

  def saveRedirects(wiki: String, redirects: RedirectTargets): Unit =
    write(redirectsPath(wiki), RedirectsKind, wiki, redirects.readAt) { line =>
      redirects.foreach((id, target) => line(s"${id.value.toString}\t$target"))
    }

  /** The titles resolved for the redirects read at `redirectsReadAt`; empty when none are kept for
    * that list.
    */
  def loadArticles(wiki: String, redirectsReadAt: Instant): Map[String, Option[Article]] =
    read(targetsPath(wiki), TargetsKind, wiki) { (readAt, lines) =>
      Option.when(readAt == redirectsReadAt)(lines.map(articleOf).toMap)
    }.flatten.getOrElse(Map.empty)

  def saveArticles(
      wiki: String,
      redirectsReadAt: Instant,
      articles: Map[String, Option[Article]]
  ): Unit =
    write(targetsPath(wiki), TargetsKind, wiki, redirectsReadAt) { line =>
      articles.foreach {
        case (title, Some(article)) =>
          line(s"$title\t${article.pageId.value.toString}\t${article.title}")
        case (title, None) => line(title)
      }
    }

  private def redirectsPath(wiki: String): Path = folder.resolve(s"$wiki$RedirectsExtension")
  private def targetsPath(wiki: String): Path = folder.resolve(s"$wiki$TargetsExtension")

  /** `use` of the file's instant and lines when it reads whole as `kind` of `wiki`, else `None`. */
  private def read[A](path: Path, kind: String, wiki: String)(
      use: (Instant, Vector[String]) => A
  ): Option[A] =
    if !Files.exists(path) then None
    else
      try
        Using.resource(
          BufferedReader(InputStreamReader(GZIPInputStream(Files.newInputStream(path)), UTF_8))
        ) { in =>
          @tailrec
          def body(lines: Vector[String]): Option[Vector[String]] = Option(in.readLine()) match
            case Some(line) if line.startsWith(EndTag) =>
              Option.when(
                line.drop(EndTag.length).toIntOption.contains(lines.size) &&
                  Option(in.readLine()).isEmpty
              )(lines)
            case Some(line) => body(lines :+ line)
            case None       => None
          for
            header <- Option(in.readLine())
            readAt <- instantOf(header, kind, wiki)
            lines <- body(Vector.empty)
          yield use(readAt, lines)
        }
      catch
        case _: IOException | _: NumberFormatException | _: IllegalArgumentException => None

  private def write(path: Path, kind: String, wiki: String, readAt: Instant)(
      lines: (String => Unit) => Unit
  ): Unit =
    atomically(path) { raw =>
      val out = OutputStreamWriter(GZIPOutputStream(raw), UTF_8)
      val count = AtomicInteger()
      def line(text: String): Unit =
        out.write(text)
        out.write('\n')
      line(Vector(Magic, kind, Format.toString, wiki, readAt.toString).mkString("\t"))
      lines { text =>
        line(text)
        count.incrementAndGet(): Unit
      }
      line(s"$EndTag${count.get.toString}")
      out.close()
    }

  /** Writes `path` through a partial file, so that it is there whole or not at all. */
  private def atomically(path: Path)(write: OutputStream => Unit): Unit =
    Files.createDirectories(path.getParent): Unit
    val partial = Files.createTempFile(path.getParent, path.getFileName.toString, ".partial")
    try
      Using.resource(BufferedOutputStream(Files.newOutputStream(partial)))(write)
      Files.move(partial, path, ATOMIC_MOVE, REPLACE_EXISTING): Unit
    finally Files.deleteIfExists(partial): Unit

object RedirectStore:

  /** How long a kept list of redirects is used. */
  val MaxAge: Duration = Duration.ofDays(1)

  /** The folder under the bot's cache that holds the files. */
  val Folder = "redirects"

  private val Magic = "mediawiki4s-redirects"
  private val RedirectsKind = "redirects"
  private val TargetsKind = "targets"
  private val Format = 1
  private val EndTag = "end\t"
  private val RedirectsExtension = ".redirects.tsv.gz"
  private val TargetsExtension = ".targets.tsv.gz"

  /** The instant of a header of `kind` and `wiki` in this format. */
  private def instantOf(header: String, kind: String, wiki: String): Option[Instant] =
    header.split('\t').toVector match
      case Vector(Magic, `kind`, format, `wiki`, readAt) if format == Format.toString =>
        try Some(Instant.parse(readAt))
        catch case _: DateTimeParseException => None
      case _ => None

  private def split(line: String): (String, String) =
    val tab = line.indexOf('\t')
    if tab < 0 then throw IllegalArgumentException("a line without a tab")
    else (line.take(tab), line.drop(tab + 1))

  private def articleOf(line: String): (String, Option[Article]) =
    line.split('\t').toVector match
      case Vector(title)              => title -> None
      case Vector(title, id, article) => title -> Some(Article(PageId(id.toLong), article))
      case _ => throw IllegalArgumentException("a line of neither one cell nor three")
