package ua.org.wikimedia.mediawiki4s.examples

import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

import scala.sys.process.Process

/** The repository's Markdown files, and what their links and headings are. The tests run from the
  * repository's root.
  */
private[examples] object Documents:

  private val Extension = ".md"
  private val Instructions = Path.of("CLAUDE.md")

  /** Folders of documents with a date, which keep the paths and links they were written with. */
  private val Dated =
    Vector("docs/superpowers/", "docs/research/", "docs/version-scan/", "reports/")
  private val LivingAmongDated = Set("docs/version-scan/README.md")

  private val Fence = "```"
  private val CodeSpan = "`[^`]*`".r
  private val Link = """\]\(([^)\s]+)""".r
  private val Scheme = "^[a-z][a-z0-9+.-]*:".r
  private val Heading = "^#{1,6} +(.*)$".r
  private val OwnAnchor = "<a (?:id|name)=\"([^\"]+)\"".r

  /** The living documents, those not yet added to git among them. `GEMINI.md` and `QWEN.md`, which
    * are links to `CLAUDE.md`, are left out.
    */
  lazy val markdown: Vector[Path] =
    Process(
      Seq("git", "-c", "core.quotePath=false") ++
        Seq("ls-files", "-co", "--exclude-standard", s"*$Extension")
    ).lazyLines.toVector
      .filter(name => LivingAmongDated(name) || !Dated.exists(name.startsWith))
      .map(Path.of(_))
      .filter(path => Files.exists(path) && !Files.isSymbolicLink(path))
      .distinct

  /** The lines outside fenced code. */
  private def prose(text: String): Vector[String] =
    val (lines, _) = text.linesIterator.foldLeft((Vector.empty[String], false)) {
      case ((kept, inside), line) if line.trim.startsWith(Fence) => (kept, !inside)
      case ((kept, true), _)                                     => (kept, true)
      case ((kept, false), line)                                 => (kept :+ line, false)
    }
    lines

  /** What the links lead to, without those in code and those with a scheme (`https:`). */
  def links(text: String): Vector[String] =
    prose(text)
      .flatMap(line => Link.findAllMatchIn(CodeSpan.replaceAllIn(line, "")).map(_.group(1)))
      .filter(Scheme.findFirstIn(_).isEmpty)

  /** A heading's id as GitHub makes it. */
  private def slug(heading: String): String =
    heading
      .replaceAll("""\]\([^)]*\)""", "]")
      .trim
      .toLowerCase(Locale.ROOT)
      .replaceAll("""[^\p{L}\p{N}_\- ]""", "")
      .replace(' ', '-')

  /** The ids that a link to a page may name. */
  def anchors(text: String): Set[String] =
    val lines = prose(text)
    val headings = lines.collect { case Heading(title) => slug(title) }
    val numbered = headings.zipWithIndex.map { (id, at) =>
      val before = headings.take(at).count(_ == id)
      if before == 0 then id else s"$id-$before"
    }
    numbered.toSet ++ lines.flatMap(OwnAnchor.findAllMatchIn(_).map(_.group(1)))

  /** Whether a link of `file` leads to a file or a folder that is there, and to a heading of it.
    * One to `file` itself needs a heading.
    */
  def leads(file: Path, target: String): Boolean =
    val (name, anchor) = target.span(_ != '#')
    val path =
      if name.isEmpty then file
      else Option(file.getParent).fold(Path.of(name))(_.resolve(name)).normalize
    Files.exists(path) && (path != file || anchor.nonEmpty) &&
    (anchor.isEmpty || !path.toString.endsWith(Extension) ||
      anchors(Files.readString(path)).contains(anchor.drop(1)))

  private val Row = "|"

  /** The `CLAUDE.md` files that the tables of a text of the root link to. */
  def mapped(text: String): Set[Path] =
    links(text.linesIterator.filter(_.startsWith(Row)).mkString("\n"))
      .map(Path.of(_))
      .filter(_.getFileName == Instructions)
      .toSet
