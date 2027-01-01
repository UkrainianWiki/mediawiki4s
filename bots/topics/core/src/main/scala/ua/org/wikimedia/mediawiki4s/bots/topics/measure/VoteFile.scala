package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.io.*
import java.lang.Long as JLong
import java.nio.ByteBuffer
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.Arrays
import java.util.zip.{CRC32C, CheckedOutputStream}

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Replacement
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, ItemId}

/** The file a [[Vote]] is kept in: a header that says what it was made of, then each reference with
  * the articles it has and the topics it has a voice for, then for each topic its voices, the bits
  * of its three sets, the two counts of every category, a byte each, and the outliers among the
  * references, the CRC-32C of all the bytes before it, a Long, and an end mark. A file whose header
  * is not the one that is asked for, or that is cut, longer than its header says or changed by a
  * byte, is not the vote.
  */
private[measure] object VoteFile:

  /** A reference's graph as a vote was made of it: its run, and the size and last change of its
    * file, which tell a graph of the same day that was made again.
    */
  final case class ReferenceFile(reference: ReferenceRun, size: Long, modified: Instant)

  /** What a vote is made of.
    *
    * @param references
    *   the references' graphs
    * @param items
    *   the topics' items, in the topics' order
    * @param local
    *   whether each of them is local
    * @param cut
    *   [[Vote.Cut]]
    * @param articles
    *   how many articles the wiki's graph has
    * @param categories
    *   how many categories it has
    * @param fingerprint
    *   a number made of the page ids and items of both, in their order
    */
  final case class Header(
      references: Vector[ReferenceFile],
      items: Vector[Option[ItemId]],
      local: Vector[Boolean],
      cut: Double,
      articles: Int,
      categories: Int,
      fingerprint: Long
  )

  /** Raised when the layout changes, or how the vote is counted. */
  private val Format = "mediawiki4s topics vote 8"

  /** `mw4sVote` in ASCII. */
  private val EndMark = 0x6d773473566f7465L

  /** How long the sum and the end mark are. */
  private val BytesAtEnd = 2 * JLong.BYTES

  private val NoItem = 0L

  /** Keeps `vote` in `file`, which is replaced whole or not at all; when it cannot be written the
    * vote is not kept.
    */
  def save(vote: Vote, header: Header, file: Path): Unit =
    try
      Files.createDirectories(file.toAbsolutePath.getParent): Unit
      Replacement.whole(file) { part =>
        val sum = CRC32C()
        val summed = CheckedOutputStream(Files.newOutputStream(part), sum)
        Using.resource(DataOutputStream(BufferedOutputStream(summed))) { out =>
          write(vote, header, out)
          // What is not written yet is not in the sum.
          out.flush()
          out.writeLong(sum.getValue)
          out.writeLong(EndMark)
        }
      }
    catch case _: IOException => ()

  private def write(vote: Vote, header: Header, out: DataOutputStream): Unit =
    out.write(bytes(header))
    vote.references.foreach { reference =>
      out.writeUTF(reference.wiki)
      written(reference.has, out)
      header.items.indices.foreach(at => out.writeBoolean(reference.voices(at)))
    }
    vote.topics.foreach { topic =>
      out.writeInt(topic.voices)
      Vector(topic.judged, topic.belonging, topic.wrong).foreach(written(_, out))
      out.write(IArray.genericWrapArray(topic.categories.voices).toArray)
      out.write(IArray.genericWrapArray(topic.categories.under).toArray)
      out.writeInt(topic.outliers.size)
      topic.outliers.foreach { reference =>
        out.writeUTF(reference.wiki)
        out.writeDouble(reference.share)
        out.writeDouble(reference.usual)
        out.writeBoolean(reference.voice)
      }
    }

  /** The vote kept in `file`, for `subjects`, the topics whose items `header` has; `None` when
    * there is none there that was made of `header` and can be read.
    */
  def load(file: Path, header: Header, subjects: Vector[CategoryNode]): Option[Vote] =
    try
      Using.resource(DataInputStream(BufferedInputStream(Files.newInputStream(file)))) { in =>
        val expected = bytes(header)
        if Arrays.equals(in.readNBytes(expected.length), expected) then
          whole(expected, in.readAllBytes()).flatMap(read(_, header, subjects))
        else None
      }
    // Missing, cut, or not to be read: the vote is made again.
    catch case _: IOException => None

  /** What `rest`, all that follows the `header` in a file, has before its sum, when sum and end
    * mark are right.
    */
  private def whole(header: Array[Byte], rest: Array[Byte]): Option[DataInputStream] =
    val length = rest.length - BytesAtEnd
    Option.when(length >= 0)(ByteBuffer.wrap(rest)).collect {
      case held
          if held.getLong(length) == sum(header, held.slice(0, length)) &&
            held.getLong(length + JLong.BYTES) == EndMark =>
        DataInputStream(ByteArrayInputStream(rest, 0, length))
    }

  private def sum(header: Array[Byte], rest: ByteBuffer): Long =
    val sum = CRC32C()
    sum.update(header)
    sum.update(rest)
    sum.getValue

  /** What follows the header, before the sum. */
  private def read(
      in: DataInputStream,
      header: Header,
      subjects: Vector[CategoryNode]
  ): Option[Vote] =
    val references = header.references.map { _ =>
      val wiki = in.readUTF()
      val has = read(in, header.articles)
      val voices = header.items.indices.filter(_ => in.readBoolean())
      Vote.Reference(wiki, has, voices.toSet)
    }
    val topics = header.items.map { _ =>
      val voices = in.readInt()
      val judged = read(in, header.articles)
      val belonging = read(in, header.articles)
      val wrong = read(in, header.articles)
      val having = counts(in, header.categories)
      val categories = Vote.CategoryCounts(having, counts(in, header.categories))
      val outliers = Vector.fill(in.readInt()) {
        val wiki = in.readUTF()
        val share = in.readDouble()
        val usual = in.readDouble()
        Vote.Outlier(wiki, share, usual, in.readBoolean())
      }
      Vote.OfTopic(voices, judged, belonging, wrong, categories, outliers)
    }
    Option.when(in.read() < 0)(Vote(subjects, topics, references))

  private def bytes(header: Header): Array[Byte] =
    val held = ByteArrayOutputStream()
    val out = DataOutputStream(held)
    out.writeUTF(Format)
    out.writeDouble(header.cut)
    out.writeInt(header.articles)
    out.writeInt(header.categories)
    out.writeLong(header.fingerprint)
    out.writeInt(header.references.size)
    header.references.foreach { file =>
      out.writeUTF(file.reference.wiki)
      out.writeLong(file.reference.run.toEpochDay)
      out.writeLong(file.size)
      out.writeLong(file.modified.getEpochSecond)
      out.writeInt(file.modified.getNano)
    }
    out.writeInt(header.items.size)
    header.items.foreach(item => out.writeLong(item.fold(NoItem)(_.value)))
    header.local.foreach(out.writeBoolean)
    out.flush()
    held.toByteArray

  private def written(set: ArticleSet, out: DataOutputStream): Unit =
    (0 until ArticleSet.words(set.articles)).foreach(at => out.writeLong(set.bits(at)))

  private def counts(in: DataInputStream, categories: Int): IArray[Byte] =
    val found = new Array[Byte](categories)
    in.readFully(found)
    IArray.unsafeFromArray(found)

  private def read(in: DataInputStream, articles: Int): ArticleSet =
    ArticleSet.ofWords(articles, Array.fill(ArticleSet.words(articles))(in.readLong()))
