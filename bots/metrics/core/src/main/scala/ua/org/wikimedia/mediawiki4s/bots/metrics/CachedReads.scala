package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.channels.ClosedByInterruptException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}
import java.security.MessageDigest
import java.time.{Duration, Instant}
import java.util.HexFormat
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.util.Using
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import upickle.default.{ReadWriter, read, write}

import InstantCodec.given

/** The wikis of `under`, with each answer kept in `folder` for [[CachedReads.MaxAge]], or for good
  * with `keep`. An answer read after `now` is used only with `keep`.
  *
  * An answer is one gzip file of JSON: when it was read, and what. Its name is the SHA-256 of the
  * stored form's number, the wiki, the method and the arguments, so no title or account is in a
  * name. The files do hold account names. A list of titles or names is asked sorted and without
  * repeats, so their order makes no other read. A file is written beside and moved into place, so
  * it is there whole or not at all, also with several threads; one that cannot be read is read
  * anew. A read that fails keeps nothing. A folder that cannot be written fails the read.
  */
final class CachedReads(under: Wikis, folder: Path, now: () => Instant, keep: Boolean)
    extends Wikis:
  import CachedReads.*

  private val oldest = AtomicReference(Option.empty[Instant])

  /** When the oldest of the answers given so far was read; `None` before the first. */
  def oldestRead: Option[Instant] = oldest.get

  def apply(wiki: String): WikiReads = new WikiReads:

    private def of[A: ReadWriter](method: String, args: String*)(ask: WikiReads => A): A =
      cached(Some(wiki), method, args)(ask(under(wiki)))

    def category(title: String): CategoryRead = of("category", title)(_.category(title))

    def template(title: String): Vector[PageRef] = of("template", title)(_.template(title))

    def linkedUsers(page: String): Vector[String] = of("linkedUsers", page)(_.linkedUsers(page))

    def articles(titles: Vector[PageTitle], period: Period): ArticlesRead =
      val asked = titles.distinct.sortBy(_.value)
      of("articles", between(period) ++ asked.map(_.value)*)(_.articles(asked, period))

    def edits(article: PageTitle, period: Period): Vector[Edit] =
      of("edits", between(period) :+ article.value*)(_.edits(article, period))

    def files(category: String, withAuthor: Boolean): Vector[FileFacts] =
      of("files", category, withAuthor.toString)(_.files(category, withAuthor))

    def accounts(names: Vector[String]): Map[String, AccountFacts] =
      val asked = names.distinct.sorted
      of("accounts", asked*)(_.accounts(asked))

    def editedIn(name: String, period: Period): Boolean =
      of("editedIn", between(period) :+ name*)(_.editedIn(name, period))

    def tagged(account: String, tag: Hashtag, period: Period): Vector[TaggedEdit] =
      of("tagged", between(period) ++ Seq(tag.text, account)*)(_.tagged(account, tag, period))

  def registeredGlobally(name: String): Option[Instant] =
    cached(None, "registeredGlobally", Seq(name))(under.registeredGlobally(name))

  def editedAnywhereBefore(name: String, at: Instant): Option[Boolean] =
    cached(None, "editedAnywhereBefore", Seq(name, at.toString))(
      under.editedAnywhereBefore(name, at)
    )

  def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead =
    cached(Some(wiki), "hashtagTool", between(period) :+ tag.text)(
      under.hashtagTool(wiki, tag, period)
    )

  /** The kept answer of this read while it may be used, else the answer of `ask`, then kept. */
  private def cached[A: ReadWriter](wiki: Option[String], method: String, args: Seq[String])(
      ask: => A
  ): A =
    val path = folder.resolve(fileName(wiki, method, args))
    val time = now()
    val answer = kept[A](path).filter(usable(_, time)).getOrElse {
      val fresh = Kept(time, ask)
      keepAt(path, fresh)
      fresh
    }
    oldest.updateAndGet(before => (before.toVector :+ answer.at).minOption): Unit
    answer.value

  private def usable(answer: Kept[?], time: Instant): Boolean =
    keep || (!answer.at.isAfter(time) && time.isBefore(answer.at.plus(MaxAge)))

  /** The answer in `path`; `None` when there is none or the file does not read whole. A read that
    * an interrupt cancelled says nothing about the file, so it fails.
    */
  private def kept[A: ReadWriter](path: Path): Option[Kept[A]] =
    try
      // GZIPInputStream leaves the file open when its header is not gzip's.
      val json = Using.resource(Files.newInputStream(path))(file =>
        Using.resource(GZIPInputStream(file))(_.readAllBytes())
      )
      Some(read[Kept[A]](json))
    catch
      case cancelled: ClosedByInterruptException => throw cancelled
      case NonFatal(_)                           => None

  private def keepAt[A: ReadWriter](path: Path, answer: Kept[A]): Unit =
    Files.createDirectories(folder): Unit
    val part = Files.createTempFile(folder, path.getFileName.toString, PartSuffix)
    try
      Using.resource(GZIPOutputStream(Files.newOutputStream(part)))(
        _.write(write(answer).getBytes(UTF_8))
      )
      Files.move(part, path, ATOMIC_MOVE, REPLACE_EXISTING): Unit
    finally Files.deleteIfExists(part): Unit

object CachedReads:

  /** How long a kept answer is used without `keep`. */
  val MaxAge: Duration = Duration.ofDays(1)

  /** The number of the stored form. A change of the form, or of what an answer means, takes a new
    * one, so that no file of an earlier form is read.
    */
  private val Format = 7

  private val Digest = "SHA-256"
  private val Extension = ".json.gz"
  private val PartSuffix = ".part"

  private final case class Kept[A](at: Instant, value: A) derives ReadWriter

  private def between(period: Period): Seq[String] =
    Seq(period.from.toString, period.until.toString)

  /** The read written as JSON, so that no two reads give one text, then hashed. A read of no one
    * wiki has a null for it.
    */
  private def fileName(wiki: Option[String], method: String, args: Seq[String]): String =
    val key = write((Format, wiki, method, args))
    val hash = MessageDigest.getInstance(Digest).digest(key.getBytes(UTF_8))
    s"${HexFormat.of.formatHex(hash)}$Extension"
