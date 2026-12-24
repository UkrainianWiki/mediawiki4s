package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.*
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}
import java.time.format.DateTimeParseException
import java.time.{Duration, Instant, LocalDate}
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.annotation.tailrec
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A wiki's redirects ([[RedirectTargets]]) and the titles resolved from them, kept for a day in
  * `folder`, one pair of files per wiki.
  *
  * `{wiki}.redirects.tsv.gz` holds a header (the format, the wiki, the instant the redirects were
  * read, the instant they were read whole, and where from), one `{id}\t{target}` line per redirect
  * in the order of the ids, and an end mark with their count, so that a file cut short is noticed.
  * `{wiki}.targets.tsv.gz` holds the targets resolved for that list (the header names the instant
  * of the list): a `{title}\t{id}\t{article}\t{via}…` line per title, the id and the article empty
  * for a title that leads to none, then each title it passed on the way, and the end mark. A title
  * holds no tab and no line break (MediaWiki refuses them). Each file is written to a partial file
  * and moved into place, so it is there whole or not at all; one that does not read whole, of
  * another format or of another wiki is as good as none.
  */
final class RedirectStore(folder: Path):
  import RedirectStore.*

  /** The redirects kept for `wiki`, when they were read whole less than [[MaxAge]] before `now`
    * (however lately they were brought up to date since).
    */
  def loadRedirects(wiki: String, now: Instant): Option[RedirectTargets] =
    read(redirectsPath(wiki), RedirectsKind, wiki) { (stamp, lines) =>
      val readAt = stamp.readAt
      val whole = stamp.firstReadAt
      Option.when(
        !readAt.isAfter(now) && !whole.isAfter(readAt) && now.isBefore(whole.plus(MaxAge))
      ) {
        val builder = RedirectTargets.builder(readAt, whole, stamp.source)
        lines.foreach { line =>
          val (id, target) = split(line)
          builder.add(PageId(id.toLong), PageTitle(target))
        }
        builder.result()
      }
    }.flatten

  def saveRedirects(wiki: String, redirects: RedirectTargets): Unit =
    val stamp = Stamp(redirects.readAt, redirects.firstReadAt, redirects.source)
    write(redirectsPath(wiki), RedirectsKind, wiki, stamp) { line =>
      redirects.foreach((id, target) => line(s"${id.value.toString}\t${target.value}"))
    }

  /** The titles resolved for the redirects read at `redirectsReadAt`; empty when none are kept for
    * that list.
    */
  def loadArticles(wiki: String, redirectsReadAt: Instant): Map[PageTitle, Resolution] =
    read(targetsPath(wiki), TargetsKind, wiki) { (stamp, lines) =>
      Option.when(stamp.readAt == redirectsReadAt)(lines.map(resolutionOf).toMap)
    }.flatten.getOrElse(Map.empty)

  def saveArticles(
      wiki: String,
      redirectsReadAt: Instant,
      articles: Map[PageTitle, Resolution]
  ): Unit =
    val stamp = Stamp(redirectsReadAt, redirectsReadAt, RedirectSource.Api)
    write(targetsPath(wiki), TargetsKind, wiki, stamp) { line =>
      articles.foreach { (title, resolution) =>
        val id = resolution.article.fold("")(_.pageId.value.toString)
        val article = resolution.article.fold("")(_.title.value)
        line((Vector(title.value, id, article) ++ resolution.via.map(_.value)).mkString("\t"))
      }
    }

  private def redirectsPath(wiki: String): Path = folder.resolve(s"$wiki$RedirectsExtension")
  private def targetsPath(wiki: String): Path = folder.resolve(s"$wiki$TargetsExtension")

  /** `use` of the file's instant and lines when it reads whole as `kind` of `wiki`, else `None`. */
  private def read[A](path: Path, kind: String, wiki: String)(
      use: (Stamp, Vector[String]) => A
  ): Option[A] =
    if !Files.exists(path) then None
    else
      try
        Using.resource(
          BufferedReader(InputStreamReader(GZIPInputStream(Files.newInputStream(path)), UTF_8))
        ) { in =>
          @tailrec
          def body(lines: Vector[String]): Option[Vector[String]] = Option(in.readLine()) match
            case Some(line) if isEnd(line) =>
              Option.when(
                line.drop(EndTag.length).toIntOption.contains(lines.size) &&
                  Option(in.readLine()).isEmpty
              )(lines)
            case Some(line) => body(lines :+ line)
            case None       => None
          for
            header <- Option(in.readLine())
            stamp <- stampOf(header, kind, wiki)
            lines <- body(Vector.empty)
          yield use(stamp, lines)
        }
      catch case _: IOException | _: NumberFormatException | _: IllegalArgumentException => None

  private def write(path: Path, kind: String, wiki: String, stamp: Stamp)(
      lines: (String => Unit) => Unit
  ): Unit =
    atomically(path) { raw =>
      val out = OutputStreamWriter(GZIPOutputStream(raw), UTF_8)
      val count = AtomicInteger()
      def line(text: String): Unit =
        out.write(text)
        out.write('\n')
      line(
        Vector(
          Magic,
          kind,
          Format.toString,
          wiki,
          stamp.readAt.toString,
          stamp.firstReadAt.toString,
          sourceText(stamp.source)
        ).mkString("\t")
      )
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
  val Folder: String = "redirects"

  private val Magic = "mediawiki4s-redirects"
  private val RedirectsKind = "redirects"
  private val TargetsKind = "targets"
  private val Format = 3
  private val ApiSource = "api"
  private val DumpSource = "dump-"
  private val EndTag = "end\t"

  /** The end mark: the tag and a count alone. A line of resolved titles has at least three fields
    * and one of redirects starts with an id, so a title `end` is never taken for it.
    */
  private def isEnd(line: String): Boolean =
    val count = line.drop(EndTag.length)
    line.startsWith(EndTag) && count.nonEmpty && count.forall(Character.isDigit)
  private val RedirectsExtension = ".redirects.tsv.gz"
  private val TargetsExtension = ".targets.tsv.gz"

  /** When a list was read, when it was read whole, and from where; a list's resolved titles carry
    * its instant.
    */
  private final case class Stamp(readAt: Instant, firstReadAt: Instant, source: RedirectSource)

  private def sourceText(source: RedirectSource): String = source match
    case RedirectSource.Api       => ApiSource
    case RedirectSource.Dump(run) => s"$DumpSource${run.toString}"

  /** The stamp of a header of `kind` and `wiki` in this format. */
  private def stampOf(header: String, kind: String, wiki: String): Option[Stamp] =
    header.split('\t').toVector match
      case Vector(Magic, `kind`, format, `wiki`, readAt, whole, source)
          if format == Format.toString =>
        try
          val from = source match
            case ApiSource                           => Some(RedirectSource.Api)
            case text if text.startsWith(DumpSource) =>
              Some(RedirectSource.Dump(LocalDate.parse(text.drop(DumpSource.length))))
            case _ => None
          from.map(Stamp(Instant.parse(readAt), Instant.parse(whole), _))
        catch case _: DateTimeParseException => None
      case _ => None

  private def split(line: String): (String, String) =
    val tab = line.indexOf('\t')
    if tab < 0 then throw IllegalArgumentException("a line without a tab")
    else (line.take(tab), line.drop(tab + 1))

  /** A line of the resolved titles: the title, the article's id and title (both empty for none),
    * then the titles passed.
    */
  private def resolutionOf(line: String): (PageTitle, Resolution) =
    line.split("\t", -1).toVector match
      case title +: "" +: "" +: via =>
        PageTitle(title) -> Resolution(None, via.map(PageTitle(_)))
      case title +: id +: article +: via =>
        val found = Article(PageId(id.toLong), PageTitle(article))
        PageTitle(title) -> Resolution(Some(found), via.map(PageTitle(_)))
      case _ => throw IllegalArgumentException("a resolved title without its article's fields")
