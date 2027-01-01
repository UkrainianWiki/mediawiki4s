package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{
  Attribute,
  AttributeFilter,
  HtmlAttributes
}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, Php, PhpNumber}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Passage
import ua.org.wikimedia.mediawiki4s.wikitext.html.files.Galleries.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.{CoreTags, LinkHtml}

/** Writes the galleries of a page (`TraditionalImageGallery::toHTML` and those made of it). */
final private[html] class Galleries(
    pictures: Pictures,
    words: FileWords,
    filter: AttributeFilter,
    links: LinkHtml
):

  /** The HTML of `gallery`, whose texts `read` gives, and the files in it that are not known. */
  def html(gallery: Gallery, read: Passage => String): (String, Vector[FileName]) =
    val style = styleOf(gallery.attributes)
    // MediaWiki reads all lines before it looks at a file.
    val asked = gallery.lines.map(line => line -> pictures.asked(line, line.words.fold("")(read)))
    val boxes = asked.map((line, options) => box(line, options, style))
    val caption = gallery.caption
      .map(read)
      .filterNot(text => text.isEmpty || text == "0")
      .fold("")(text => s"\n\t<li class=\"gallerycaption\">$text</li>")
    val opening = s"<ul${HtmlAttributes.written(ofList(gallery.attributes, style))}>"
    val unknown = boxes.collect { case (_, Some(name)) => name }
    (s"$opening$caption${boxes.map((html, _) => html).mkString}\n</ul>", unknown)

  private def styleOf(attributes: Vector[Attribute]): Style =
    val all = attributes.map(one => one.name -> one.value).toMap
    val mode = all.get("mode").flatMap(GalleryMode.of).getOrElse(GalleryMode.Traditional)
    def side(name: String) =
      all.get(name).flatMap(words.widthOf).filter(_ > 0).getOrElse(UsualSide)
    val perRow = all.get("perrow").filter(isPositive).filterNot(_ => mode.isPacked)
    Style(
      mode,
      side("widths"),
      side("heights"),
      perRow.fold(0L)(PhpNumber.whole),
      all.contains("showfilename"),
      all.contains("showthumbnails")
    )

  /** `>= 0`, which compares what is no number by its letters. */
  private def isPositive(text: String): Boolean =
    if PhpNumber.isNumeric(text) then PhpNumber.number(text) >= 0 else text >= "0"

  private def ofList(attributes: Vector[Attribute], style: Style): Vector[Attribute] =
    val own = filter.allowed(attributes, "ul")
    val slides =
      if style.mode != GalleryMode.Slideshow then own
      else if style.hasThumbnails then changed(own, Slides)(_ => "1")
      else own.filterNot(_.name == Slides)
    val named = changed(slides, "class"): old =>
      s"${old.getOrElse("")} gallery mw-gallery-${style.mode.name}".trim
    if style.perRow <= 0 then named
    else
      val row = (BigInt(style.width) + style.mode.around) * style.perRow
      changed(named, "style")(old => s"max-width: ${pixels(row)};${old.getOrElse("")}")

  /** `all` with the attribute `name`, in its place or, when it is a new one, at the end. */
  private def changed(all: Vector[Attribute], name: String)(
      value: Option[String] => String
  ): Vector[Attribute] =
    val at = all.indexWhere(_.name == name)
    if at < 0 then all :+ Attribute(name, value(None))
    else all.updated(at, Attribute(name, value(Some(all(at).value))))

  /** The box of `line`, and its file when nobody knows it. */
  private def box(line: Gallery.Line, options: FileOptions, style: Style) =
    val shown = pictures.inGallery(line, options, style.asked, style.mode.shrunk)
    val inside = shown.picture.fold(CoreTags.unsupported(line.written))(_.html)
    val made = shown.picture.flatMap(_.width)
    val thumb = made match
      case None        => s"height: ${pixels(BigInt(style.height) + style.mode.padding)};"
      case Some(width) =>
        val height =
          if style.mode != GalleryMode.Traditional then ""
          else s" height: ${pixels(BigInt(style.height) + style.mode.padding)};"
        s"width: ${style.widthOfThumb(width)};$height"
    val name = if style.hasNames then nameOf(shown.title) else ""
    val width = shown.picture.flatMap(one => one.width.orElse(one.failedWidth))
    val html = s"\n\t\t<li class=\"gallerybox\" style=\"width: ${style.widthOfBox(width)}\">" +
      s"\n\t\t\t<div class=\"thumb\" style=\"$thumb\">$inside</div>" +
      style.textBelow(s"$name${options.caption}", width) + "\n\t\t</li>"
    (html, Option.when(shown.picture.isEmpty)(line.file).flatten)

  // `TraditionalImageGallery::getCaptionHtml`
  private def nameOf(title: Title): String =
    val (address, name) = links.target(Gallery.named(title))
    val elsewhere = if title.interwiki.isDefined then "extiw " else ""
    val attributes = Vector(
      Attribute("href", address),
      Attribute("class", s"${elsewhere}galleryfilename galleryfilename-truncate"),
      Attribute("title", name)
    )
    val text = Escaping.htmlWithApostrophe(title.text.value)
    s"<a${HtmlAttributes.written(attributes)}>$text</a>\n"

private[html] object Galleries:

  /** `$wgGalleryOptions`, which nothing tells of a wiki: Wikimedia's have the same. */
  private val UsualSide = 120L

  private val Slides = "data-showthumbnails"

  /** What a gallery asks for. `perRow` is 0 where the width of the page decides. */
  final private case class Style(
      mode: GalleryMode,
      width: Long,
      height: Long,
      perRow: Long,
      hasNames: Boolean,
      hasThumbnails: Boolean
  ):

    /** The size to ask for each picture. */
    def asked: AskedSize =
      if !mode.isPacked then AskedSize(Some(width), Some(height))
      else
        // The height alone is to decide.
        val wide = height.toDouble * GalleryMode.WideTimes + GalleryMode.WideMore
        AskedSize(Some(scaled(wide)), Some(scaled(height.toDouble)))

    // `(int)`, which makes 0 of what no whole number holds.
    private def scaled(side: Double): Long =
      val whole = math.floor(side * GalleryMode.Scale)
      if whole >= Long.MaxValue.toDouble then 0 else whole.toLong

    /** The width of what stands around a picture `thumb` wide. */
    def widthOfThumb(thumb: Long): String =
      if mode.isPacked then pixels(packed(thumb.toDouble))
      else pixels(BigInt(width) + mode.padding)

    /** That of the box of a picture `thumb` wide, `None` for one that is not there. */
    def widthOfBox(thumb: Option[Long]): String =
      if mode.isPacked then pixels(packedBox(thumb))
      else pixels(BigInt(width) + mode.padding + mode.boxPadding)

    private def packedBox(thumb: Option[Long]): Double =
      packed(thumb.fold(width * GalleryMode.Scale)(_.toDouble)) + mode.boxPadding

    private def packed(thumb: Double): Double =
      thumb.max(GalleryMode.Narrowest * GalleryMode.Scale) / GalleryMode.Scale

    /** `text` as it stands below, or over, a picture `thumb` wide. */
    def textBelow(text: String, thumb: Option[Long]): String =
      val inside = s"\n\t\t\t<div class=\"gallerytext\">$text</div>"
      if !mode.isOver then inside
      else if Php.trimmed(text).isEmpty then ""
      else
        val most = math.ceil(packedBox(thumb) - mode.boxPadding - GalleryMode.OverMargin)
        s"\n\t\t\t<div class=\"gallerytextwrapper\" style=\"width: ${pixels(most)}\">" +
          s"${inside.trim}\n\t\t\t</div>"

  /** A whole number that no `Long` holds is written as PHP writes one with a point. */
  private def pixels(size: BigInt): String =
    if size.isValidLong then s"${size}px" else pixels(size.toDouble)

  private def pixels(size: Double): String = s"${PhpNumber.text(size)}px"

/** How the pictures of a gallery stand.
  *
  * @param padding
  *   what is left free around a picture, both sides together
  * @param boxPadding
  *   the same around its box
  * @param borders
  *   how much the borders take in a row
  */
private[html] enum GalleryMode(
    val name: String,
    val padding: Int,
    val boxPadding: Int,
    borders: Int
):
  case Traditional extends GalleryMode("traditional", 30, 5, 8)
  case Nolines extends GalleryMode("nolines", 0, 5, 4)
  case Slideshow extends GalleryMode("slideshow", 30, 5, 8)
  case Packed extends GalleryMode("packed", 0, 2, 8)
  case PackedHover extends GalleryMode("packed-hover", 0, 2, 8)
  case PackedOverlay extends GalleryMode("packed-overlay", 0, 2, 8)

  /** All that a picture takes in a row beside its own width. */
  def around: Int = padding + boxPadding + borders

  /** Whether the pictures of a row are of one height and fill it. */
  def isPacked: Boolean = this == Packed || isOver

  /** Whether the words stand over the picture. */
  def isOver: Boolean = this == PackedHover || this == PackedOverlay

  /** `made` in the size in which the page shows it: a packed one has been asked for larger, so that
    * a script may make it wider.
    */
  def shrunk(made: Thumbnail): Thumbnail =
    if !isPacked then made
    else made.copy(width = GalleryMode.shrunk(made.width), height = GalleryMode.shrunk(made.height))

private[html] object GalleryMode:

  /** `None` for a name that MediaWiki does not know. */
  def of(name: String): Option[GalleryMode] =
    val small = name.toLowerCase(Locale.ROOT)
    values.find(_.name == small)

  /** How much larger a packed picture is asked for. */
  private[files] val Scale = 1.5

  /** A packed picture is asked for so many times wider than high, and a little more. */
  private[files] val WideTimes = 10
  private[files] val WideMore = 100

  /** Words need some place below a packed picture. */
  private[files] val Narrowest = 60

  /** How much narrower than the picture the words over it are. */
  private[files] val OverMargin = 20

  private def shrunk(side: Long): Long = math.ceil(side / Scale).toLong
