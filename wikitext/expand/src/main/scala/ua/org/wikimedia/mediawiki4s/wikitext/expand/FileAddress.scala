package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.record.{FileFacts, FileKind}
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, WikiSyntax}

import Problem.Kind

/** `{{filepath:…}}`, the address of a file or of a picture of it in another size
  * (`CoreParserFunctions::filepath`).
  */
private[expand] object FileAddress:

  private val Id = "filepath"

  val ById: Map[String, PlainCall => Result] = Map(Id -> (call => Result.Text(address(call))))

  /** The files that the text of a page asks for itself, not by a call. */
  def namedIn(document: Document, titles: Titles): Vector[FileName] =
    PageCalls.firstOf(Id, document).flatMap(fileOf(_, titles)).map(nameOf)

  private def nameOf(title: Title): FileName = FileName(title.text.value)

  private def address(call: PlainCall): String =
    val run = call.run
    val rules = run.site.files.getOrElse(throw Unsupported(Kind.NoFunction(Id)))
    val isBefore = call(1) == Nowiki
    val size = Size.read(call(if isBefore then Second else 1), run.site.syntax)
    val found = for
      title <- fileOf(call.first, run.titles)
      facts <- run.pages.fileOfAddress(title)
    yield
      val url = urlOf(facts, size, rules)
        .getOrElse(throw Unsupported(Kind.NoFile(nameOf(title))))
      val whole = if isOfServer(url) then run.site.general.server + url else url
      if isBefore || call(Second) == Nowiki then run.escaped(whole) else whole
    found.getOrElse("")

  private val Nowiki = "nowiki"

  /** The number of the argument after the first one that may be a size. */
  private val Second = 2

  /** Whether `url` is one on the wiki's own server, which it does not name. */
  private def isOfServer(url: String): Boolean = url.startsWith("/") && !url.startsWith("//")

  /** `None` when the wiki's extensions decide it, as for a book or a sound that has a size asked.
    */
  private def urlOf(facts: FileFacts, size: Option[Size], rules: FileRules): Option[String] =
    size match
      case None => rules.original(facts)
      case _ if facts.kind == FileKind.Other || facts.width <= 0 || facts.height <= 0 => None
      case Some(Size(0, _))                                                           =>
        rules.original(facts)
      case Some(Size(width, height)) =>
        rules.thumbnail(facts, AskedSize(Some(width), height), FileRules.English).map(_.url)

  /** The file `name`, as one of `Media:` (`File::normalizeTitle`). */
  private def fileOf(name: String, titles: Titles): Option[Title] =
    titles
      .nameOf(Namespace.File)
      .flatMap(prefix => titles.readPlain(s"$prefix:$name"))
      .filter(_.ns == Namespace.File)
      .map(title => Title(Namespace.Media, title.text))

  /** A size as it is written, where a side may be 0 (`Parser::parseWidthParam`). */
  private final case class Size(width: Long, height: Option[Long])

  private object Size:

    private val End = "\\s*+(?:px)?+\\s*+"
    private val Both = s"([0-9]*+)x([0-9]*+)$End".r
    private val Width = s"([0-9]*+)$End".r

    def read(written: String, syntax: WikiSyntax): Option[Size] =
      if written.isEmpty then None
      else
        syntax.insideWord("img_width", written).getOrElse(written) match
          case Both(width, height) => Some(Size(number(width), Some(number(height))))
          case Width(width)        => Some(Size(number(width), None))
          case _                   => None

    private def number(digits: String): Long =
      val plain = digits.dropWhile(_ == '0')
      if plain.isEmpty then 0L else plain.toLongOption.getOrElse(Long.MaxValue)
