package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.record.FileKind
import ua.org.wikimedia.mediawiki4s.title.{MarkupWords, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Php, Protocols}

/** What a page says of a picture, `[[File:A.jpg|thumb|100px|words]]`.
  *
  * @param upright
  *   `Some(None)` for `upright` without a number
  * @param alt
  *   the text for those who do not see the picture, when the page gives one
  * @param lang
  *   the language of the texts of a drawing
  * @param caption
  *   HTML, the last part that is no option
  * @param title
  *   its text, for a picture that shows no caption
  */
final private[html] case class FileOptions(
    frame: Option[FileFrame],
    side: Option[String],
    line: Option[String],
    size: FileSize,
    upright: Option[Option[String]],
    hasBorder: Boolean,
    alt: Option[String],
    kind: Option[String],
    link: FileLink,
    lang: Option[String],
    caption: String,
    title: String
):

  /** Whether the caption stands under the picture. */
  def hasVisibleCaption: Boolean = frame.exists(_ != FileFrame.Frameless)

/** How a picture stands in the page. */
private[html] enum FileFrame:
  case Thumb, Framed, Frameless

  /** Another file, `name`, is shown in its place. */
  case Manual(name: String)

/** Where a picture leads to. */
private[html] enum FileLink:

  /** The page of the file. */
  case Description
  case Nowhere
  case Page(title: Title)
  case Web(address: String)

/** The size that a page asks for, each side over 0. */
final private[html] case class FileSize(width: Option[Long], height: Option[Long]):

  def isEmpty: Boolean = width.isEmpty && height.isEmpty

private[html] object FileSize:

  val Unset: FileSize = FileSize(None, None)

  // Blanks are read once: a page may have a million of them.
  private val End = "\\s*+(?:px\\s*+)?+"
  private val Both = s"([0-9]*)x([0-9]*)$End".r
  private val Width = s"([0-9]*)$End".r

  /** `100`, `100x50` or `x50`; a second `px` does no harm (`Parser::parseWidthParam`). */
  def read(written: String): Option[FileSize] =
    val size = written match
      case Both(width, height) => FileSize(number(width), number(height))
      case Width(width)        => FileSize(number(width), None)
      case _                   => Unset
    Option.unless(size.isEmpty)(size)

  /** `100` or `100px` alone (`parseWidthParam` without a height). */
  def widthOf(written: String): Option[Long] = written match
    case Width(width) => number(width)
    case _            => None

  private def number(digits: String): Option[Long] =
    val plain = digits.dropWhile(_ == '0')
    Option.when(plain.nonEmpty)(plain.toLongOption.getOrElse(Long.MaxValue))

private[html] object FileOptions:

  /** What a page needs of a text of an option: `plain` its text without tags, `title` the page that
    * it names, `protocols` how an address of the web begins.
    */
  trait Reader:
    def plain(html: String): String
    def title(name: String): Option[Title]
    def protocols: Protocols

    /** Whether `text` is an address of the web and nothing else. */
    def isAddress(text: String): Boolean

    /** Counts `link` among those of the page, also when another one wins. */
    def record(link: FileLink): Unit

  private val Empty = FileOptions(
    None,
    None,
    None,
    FileSize.Unset,
    None,
    hasBorder = false,
    None,
    None,
    FileLink.Description,
    None,
    "",
    ""
  )

  /** Those of `text`, what stands after the first `|` with its links read, for a file of `kind`,
    * `None` a missing one (`Parser::makeImageInternal`). A part that is no option, or has a value
    * that it cannot have, is the caption.
    */
  def read(text: String, kind: Option[FileKind], words: FileWords, reader: Reader): FileOptions =
    read(text, reader): (so, part) =>
      words.find(part, kind).flatMap(so.withWord(_, reader))

  /** The same in a gallery, where all but a few words are part of the caption, and a link that
    * leads nowhere is left out.
    */
  def inGallery(
      text: String,
      kind: Option[FileKind],
      words: FileWords,
      reader: Reader
  ): FileOptions =
    read(text, reader): (so, part) =>
      words
        .find(part, kind)
        .filter(word => InGallery(word.id))
        .flatMap(word => so.withWord(word, reader).orElse(Option.when(word.id == "link")(so)))

  private val InGallery = Set("alt", "class", "link", "lang")

  private def read(text: String, reader: Reader)(
      withOption: (Links, String) => Option[Links]
  ): FileOptions =
    val found = parts(text).foldLeft(Links(Empty)): (so, part) =>
      withOption(so, Php.trimmed(part))
        .getOrElse(so.copy(options = so.options.copy(caption = part)))
    val options = found.options.copy(link = found.link)
    // A text that nobody sees under the picture is told in its place.
    if options.hasVisibleCaption || options.caption.isEmpty then options
    else
      val told = reader.plain(options.caption)
      options.copy(alt = options.alt.orElse(Some(told)), title = told)

  /** The links given so far, of which one to the web counts before one to a page. */
  final private case class Links(
      options: FileOptions,
      web: Option[String] = None,
      page: Option[Title] = None,
      isNowhere: Boolean = false
  ):

    def link: FileLink =
      web
        .map(FileLink.Web(_))
        .orElse(page.map(FileLink.Page(_)))
        .getOrElse(if isNowhere then FileLink.Nowhere else FileLink.Description)

    /** With the option `word`, `None` when its value is none that it can have. */
    def withWord(word: FileWord, reader: Reader): Option[Links] =
      val value = word.value.getOrElse("")
      val isPlain = word.value.forall(one => Numeric.matches(Php.trimmed(one)))
      word.id match
        case "width" =>
          FileSize
            .read(value)
            .map: size =>
              changed: so =>
                val width = size.width.orElse(so.size.width)
                so.copy(size = FileSize(width, size.height.orElse(so.size.height)))
        case "lang" =>
          Option.when(Languages.isTag(value))(changed(_.copy(lang = Some(value))))
        case "alt"         => Some(changed(_.copy(alt = Some(reader.plain(value)))))
        case "class"       => Some(changed(_.copy(kind = Some(reader.plain(value)))))
        case "link"        => withLink(reader.plain(value), reader)
        case "manualthumb" => framed(FileFrame.Manual(reader.plain(value)))
        case "thumbnail"   => framed(FileFrame.Thumb)
        case "framed"      => framed(FileFrame.Framed)
        case "frameless"   => framed(FileFrame.Frameless)
        case _ if !isPlain => None
        case "border"      => Some(changed(_.copy(hasBorder = true)))
        case "upright"     => Some(changed(_.copy(upright = Some(word.value))))
        case side if FileWords.Sides.contains(side) =>
          Some(changed(so => so.copy(side = so.side.orElse(Some(side)))))
        case line => Some(changed(so => so.copy(line = so.line.orElse(Some(line)))))

    private def changed(change: FileOptions => FileOptions): Links = copy(options = change(options))

    /** The first one counts. */
    private def framed(frame: FileFrame): Option[Links] =
      Option.when(options.frame.isEmpty)(changed(_.copy(frame = Some(frame))))

    // `Parser::parseLinkParameter`
    private def withLink(target: String, reader: Reader): Option[Links] =
      val found =
        if target.isEmpty then Some(FileLink.Nowhere)
        else if reader.protocols.begins(target) then
          Option.when(reader.isAddress(target))(FileLink.Web(target))
        else reader.title(target).map(FileLink.Page(_))
      found.foreach(reader.record)
      found.map:
        case FileLink.Web(address) => copy(web = Some(address))
        case FileLink.Page(title)  => copy(page = Some(title))
        case _                     => copy(isNowhere = true)

  /** What PHP takes for a number (`is_numeric`). */
  private val Numeric = "[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?".r

  private val Open = "-{"
  private val Close = "}-"

  /** `text` cut at each `|` that stands in no `-{…}-` (`StringUtils::delimiterExplode`). */
  def parts(text: String): Vector[String] =
    @tailrec def from(start: Int, at: Int, depth: Int, so: Vector[String]): Vector[String] =
      if at >= text.length then so :+ text.substring(start)
      else if text.startsWith(Open, at) then from(start, at + Open.length, depth + 1, so)
      else if text.startsWith(Close, at) then from(start, at + Close.length, depth - 1, so)
      else if text.charAt(at) == '|' && depth == 0 then
        from(at + 1, at + 1, depth, so :+ text.substring(start, at))
      else from(start, at + 1, depth, so)
    from(0, 0, 0, Vector.empty)

/** One of the wiki's words for a picture, by MediaWiki's name for it without `img_`, and what the
  * page gives with it.
  */
final private[html] case class FileWord(id: String, value: Option[String])

/** The words of a wiki for its pictures, and the English ones where it has told none. */
final private[html] class FileWords(words: MarkupWords):

  import FileWords.*

  private val general = Order.flatMap(patterns)
  private val forDrawings = sorted(general ++ patterns("lang") ++ patterns("width"))
  private val forOthers = sorted(general ++ patterns("width"))
  private val manual = patterns("manualthumb")
  private val width = patterns("width")

  /** The word that `part` is, for a file of `kind`, `None` a missing one. */
  def find(part: String, kind: Option[FileKind]): Option[FileWord] =
    first(if kind.contains(FileKind.Svg) then forDrawings else forOthers, part)

  /** The width that `text` gives, `200`, `200px` or as the wiki writes it. */
  def widthOf(text: String): Option[Long] =
    FileSize.widthOf(first(width, text).flatMap(_.value).getOrElse(text))

  /** The name of the file that is shown in another one's place. */
  def manualOf(part: String): Option[String] = first(manual, part).flatMap(_.value)

  private def first(all: Vector[Pattern], part: String): Option[FileWord] =
    all.iterator.flatMap(_.read(part)).nextOption()

  private def patterns(id: String): Vector[Pattern] =
    words.others.get(s"img_$id") match
      case Some(own) =>
        own.toVector.sortBy(_.text).map(word => Pattern(id, word.text, word.caseSensitive))
      case None => English(id).map(Pattern(id, _, true))

  /** Words whose case does not matter come first in MediaWiki. */
  private def sorted(all: Vector[Pattern]): Vector[Pattern] = all.sortBy(_.isCaseSensitive)

private[html] object FileWords:

  val Sides: Vector[String] = Vector("left", "right", "center", "none")

  /** In MediaWiki's order: a part may be more than one of them. */
  private val Order: Vector[String] = Sides ++
    Vector("baseline", "sub", "super", "top", "text_top", "middle", "bottom", "text_bottom") ++
    Vector("thumbnail", "framed", "frameless", "border") ++
    Vector("manualthumb", "upright", "link", "alt", "class")

  private val English: Map[String, Vector[String]] =
    (Order.map(id => id -> Vector(id.replace('_', '-'))) ++ Vector(
      "center" -> Vector("center", "centre"),
      "super" -> Vector("super", "sup"),
      "thumbnail" -> Vector("thumb", "thumbnail"),
      "framed" -> Vector("frame", "framed", "enframed"),
      "manualthumb" -> Vector("thumbnail=$1", "thumb=$1"),
      "upright" -> Vector("upright", "upright=$1", "upright $1"),
      "link" -> Vector("link=$1"),
      "alt" -> Vector("alt=$1"),
      "class" -> Vector("class=$1"),
      "lang" -> Vector("lang=$1"),
      "width" -> Vector("$1px")
    )).toMap

  /** The word `text`, in which `$1` stands for a value. */
  final private class Pattern(id: String, text: String, val isCaseSensitive: Boolean):
    private val place = text.indexOf("$1")
    private val before = if place < 0 then text else text.substring(0, place)
    private val after = if place < 0 then "" else text.substring(place + "$1".length)

    def read(part: String): Option[FileWord] =
      val isIt = part.length >= before.length + after.length &&
        part.regionMatches(!isCaseSensitive, 0, before, 0, before.length) &&
        part.regionMatches(
          !isCaseSensitive,
          part.length - after.length,
          after,
          0,
          after.length
        )
      val value = if isIt then part.substring(before.length, part.length - after.length) else ""
      if !isIt || (if place < 0 then value.nonEmpty else value.contains('\n')) then None
      else Some(FileWord(id, Option.when(place >= 0)(value)))
