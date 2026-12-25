package ua.org.wikimedia.mediawiki4s.bots.topics

import java.io.{ByteArrayOutputStream, DataOutputStream, IOException}
import java.lang.Long as JLong
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.{Files, Path}
import java.security.MessageDigest
import java.time.LocalDate
import java.util.HexFormat
import java.util.regex.Pattern
import java.util.zip.CRC32C

import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{Rule, RuleEngine}

/** The links that rules select, kept in files beside the graph and the statements that they were
  * selected from, a file for each rule.
  *
  * A file's name says all that its links depend on: the graph's file and the statements' file, each
  * by its name, its size and the time of its last change, and the rule's text, the topic and
  * [[rule.RuleEngine.Format]]. So a changed text looks for another file, and nobody has to notice
  * that one is old. It holds the bits of the [[LinkSet]] and a CRC-32C of its name and them; one
  * that is missing, cut short or changed by a byte is made again, and one that cannot be written is
  * done without.
  *
  * @param graph
  *   what tells the graph's file from another
  * @param statements
  *   the same of the statements' file
  */
final class KeptSelections private (
    folder: Path,
    wiki: String,
    private val graph: String,
    private val statements: String
):
  import KeptSelections.*

  /** Whether they are of the same files. */
  private def isOf(other: KeptSelections): Boolean =
    graph == other.graph && statements == other.statements

  /** The links, of the `links` of the graph, that `rule` selects for the topic of the category
    * `topic`; `run` works them out when they are not kept.
    */
  private[topics] def apply(rule: Rule, topic: Option[String], links: Int)(
      run: => LinkSet
  ): LinkSet =
    val name = s"${start(wiki)}$graph-$statements-${key(rule, topic)}$Ending"
    val file = folder.resolve(name)
    read(file, links).getOrElse {
      val made = run
      write(file, made)
      made
    }

object KeptSelections:

  /** How many files there are, and their bytes together. */
  final case class Size(files: Int, bytes: Long)

  private val Name = "selection"
  private val Ending = ".links"

  /** Raised when the layout of a file changes. */
  private val Layout = 1

  /** How many hexadecimal digits name a graph or the statements. */
  private val DigitsOfFile = 16

  /** How many name a rule with its topic: 128 bits. */
  private val DigitsOfRule = 32

  /** What `read` gives, and beside it the selections of the graph and the statements that it reads:
    * of the run `run` of the wiki, else of the newest one, and of the file `statements`, else of
    * the newest one that is kept. None when one of the files is replaced while `read` runs: nobody
    * knows then which of the two it has read.
    */
  private[topics] def beside[A](
      kept: Kept,
      wiki: String,
      run: Option[LocalDate],
      statements: Option[Path]
  )(read: => A): (A, Option[KeptSelections]) =
    def now: Option[KeptSelections] = for
      day <- run.orElse(kept.graphs(wiki).headOption)
      facts <- statements.orElse(kept.statements(wiki).headOption.map(kept.statementsFile(wiki, _)))
      graph <- named(kept.graphFile(wiki, day))
      said <- named(facts)
    yield KeptSelections(kept.folder, wiki, graph, said)
    val before = now
    val found = read
    (found, before.filter(was => now.exists(was.isOf)))

  /** What the kept selections of `wiki` take. */
  def size(kept: Kept, wiki: String): Size = sizeOf(files(kept, wiki))

  /** What [[clean]] did.
    *
    * @param removed
    *   what the files took that it removed
    * @param left
    *   why each of the others could not be removed
    */
  private[topics] final case class Cleaned(removed: Size, left: Vector[IOException])

  /** Removes the selections of `wiki` that are of a graph or of statements that are not kept any
    * more, or not as they were. One that cannot be removed stays: nothing reads it.
    */
  private[topics] def clean(kept: Kept, wiki: String): Cleaned =
    val graphs = kept.graphs(wiki).map(kept.graphFile(wiki, _)).flatMap(named).toSet
    val statements = kept.statements(wiki).map(kept.statementsFile(wiki, _)).flatMap(named).toSet
    val gone = files(kept, wiki).filterNot { file =>
      graphs(file.graph) && statements(file.statements)
    }
    val (left, removed) = gone.partitionMap { file =>
      val size = sizeOf(Vector(file))
      try
        Files.deleteIfExists(file.path): Unit
        Right(size)
      catch case error: IOException => Left(error)
    }
    Cleaned(Size(removed.map(_.files).sum, removed.map(_.bytes).sum), left)

  /** A file of the folder, by the parts of its name. */
  private final case class Found(path: Path, graph: String, statements: String)

  private def files(kept: Kept, wiki: String): Vector[Found] =
    val part = s"([0-9a-f]{${DigitsOfFile.toString}})"
    val rule = s"[0-9a-f]{${DigitsOfRule.toString}}"
    val name = s"${Pattern.quote(start(wiki))}$part-$part-$rule${Pattern.quote(Ending)}".r
    if !Files.isDirectory(kept.folder) then Vector.empty
    else
      val all = Using.resource(Files.list(kept.folder))(_.iterator.asScala.toVector)
      all.flatMap { path =>
        path.getFileName.toString match
          case name(graph, statements) => Some(Found(path, graph, statements))
          case _                       => None
      }

  private def sizeOf(files: Vector[Found]): Size =
    // Another `prepare` may remove one meanwhile.
    val sizes = files.flatMap(file => found(file.path)).map(_.size)
    Size(sizes.size, sizes.sum)

  private def start(wiki: String): String = s"$Name-$wiki-"

  private def found(file: Path): Option[BasicFileAttributes] =
    try Some(Files.readAttributes(file, classOf[BasicFileAttributes]))
    catch case _: IOException => None

  /** What tells the file from every other, and from itself when it is replaced. */
  private def named(file: Path): Option[String] = found(file).map { about =>
    val changed = about.lastModifiedTime.toInstant
    digits(DigitsOfFile) { out =>
      out.writeUTF(file.getFileName.toString)
      out.writeLong(about.size)
      out.writeLong(changed.getEpochSecond)
      out.writeInt(changed.getNano)
    }
  }

  private def key(rule: Rule, topic: Option[String]): String = digits(DigitsOfRule) { out =>
    out.writeInt(Layout)
    out.writeInt(RuleEngine.Format)
    out.writeUTF(rule.text)
    out.writeBoolean(topic.isDefined)
    topic.foreach(out.writeUTF)
  }

  /** The first `count` hexadecimal digits of the SHA-256 of what `write` writes. */
  private def digits(count: Int)(write: DataOutputStream => Unit): String =
    val bytes = ByteArrayOutputStream()
    write(DataOutputStream(bytes))
    val sum = MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray)
    HexFormat.of.formatHex(sum).take(count)

  private def sum(file: Path, bits: ByteBuffer): Long =
    val sum = CRC32C()
    sum.update(file.getFileName.toString.getBytes(UTF_8))
    sum.update(bits)
    sum.getValue

  private def read(file: Path, links: Int): Option[LinkSet] =
    val count = LinkSet.words(links)
    val length = count * JLong.BYTES
    val bytes =
      try Some(Files.readAllBytes(file))
      catch case _: IOException => None
    bytes.filter(_.length == length + JLong.BYTES).map(ByteBuffer.wrap).collect {
      case held if held.getLong(length) == sum(file, held.slice(0, length)) =>
        val words = new Array[Long](count)
        held.asLongBuffer.get(words): Unit
        LinkSet.ofWords(links, words)
    }

  private def write(file: Path, set: LinkSet): Unit =
    val length = LinkSet.words(set.links) * JLong.BYTES
    val held = ByteBuffer.allocate(length + JLong.BYTES)
    (0 until LinkSet.words(set.links)).foreach(at => held.putLong(set.bits(at)))
    held.putLong(sum(file, held.slice(0, length))): Unit
    try Replacement.whole(file)(part => Files.write(part, held.array): Unit)
    catch case _: IOException => ()
