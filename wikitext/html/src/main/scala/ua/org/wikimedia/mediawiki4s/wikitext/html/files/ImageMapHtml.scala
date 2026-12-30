package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.HexFormat
import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.title.{FileName, Namespace, SiteInfo}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute as Written, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.{Attribute, Element, PlainTree}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Codes, Php, PhpNumber, Titles, Urls}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Passage
import ua.org.wikimedia.mediawiki4s.wikitext.html.files.ImageMap.{Area, Areas, Shape, Target}
import ua.org.wikimedia.mediawiki4s.wikitext.html.files.ImageMapHtml.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.{LinkHolders, LinkHtml, WebLinks}

/** Writes the image maps of a page (`ImageMap::render`): makes the picture as any other, and then
  * changes its HTML. `unmarked` puts back what stands behind marks.
  */
final private[html] class ImageMapHtml(
    pictures: Pictures,
    titles: Titles,
    general: SiteInfo.General,
    links: LinkHtml,
    holders: LinkHolders,
    web: WebLinks,
    unmarked: String => String
):

  /** The HTML of `map`, whose texts `read` gives; `None` when its file is not known. */
  def html(map: ImageMap, read: Passage => String): Option[String] =
    val options = map.options.fold("")(read)
    val hasNone = IsNone.matcher(options).find()
    pictures
      .html(map.file, if hasNone then options else s"$options|none")
      .map: written =>
        // What stands behind a mark may be another image map, whose links wait in their own way.
        val whole = holders.openedAsTags(unmarked(holders.asTags(written)))
        val tree = PlainTree.of(Codes.normal(whole))
        val shown = pictureIn(tree).flatMap(picture => scaleOf(map.file, picture).map(picture -> _))
        (shown, map.areas) match
          case (None, _)                              => error(read(map.noPicture))
          case (_, Left(wrong))                       => error(read(wrong))
          case (Some((picture, scale)), Right(areas)) =>
            areas.all.foreach(record)
            val made = changed(tree, picture, map, areas, scale, hasNone)
            holders.asComments(made.replace("\n", ""))

  /** The files that `map` seems to show. */
  def filesOf(map: ImageMap): Vector[FileName] =
    val options = map.options.fold("")(_.expanded.text)
    map.file +: pictures.othersIn(s"|$options")

  /** The first picture of `tree` with the elements around it. */
  private def pictureIn(tree: Element): Option[Picture] =
    for
      image <- PlainTree.elements(tree).find(_.tag.name == "img")
      link <- PlainTree.parent(image)
      whole <- PlainTree.parent(link)
    yield Picture(image, link, whole)

  /** How much smaller the picture is than its file. */
  private def scaleOf(file: FileName, picture: Picture): Option[Double] =
    def side(name: String) =
      PlainTree.attribute(picture.image, name).fold(0L)(PhpNumber.whole)
    val shown = side("width") + side("height")
    pictures
      .sidesOf(file)
      .filter(sides => sides > 0 && shown > 0)
      .map(shown.toDouble / _)

  private def changed(
      tree: Element,
      picture: Picture,
      map: ImageMap,
      areas: Areas,
      scale: Double,
      hasNone: Boolean
  ): String =
    val whole = picture.whole
    val types = PlainTree.attribute(whole, "typeof").getOrElse("").split(' ').toSet
    val hasFrame = types.contains(Thumb) || types.contains(Framed)
    val sign = Option.unless(types.contains(Thumb))(areas.corner.name).flatten
    val leads = types.contains(Thumb) || sign.isDefined

    val parts = areas.ofParts.map(ofPart(_, scale))
    val name = Option.when(parts.nonEmpty)(nameOf(parts))
    val image = PlainTree.attributes(picture.image) ++
      name.map(name => Attribute("usemap", s"#$name"))
    val address = Urls.local(titles.format(map.title), "", general)
    val withPage =
      if leads && !image.exists(_.name == "resource") then image :+ Attribute("resource", address)
      else image

    val caption = PlainTree.elements(tree).find(_.tag.name == "figcaption")
    val words = Option
      .unless(hasFrame)(caption.fold("")(one => Php.trimmed(PlainTree.text(one))))
      .filterNot(text => text.isEmpty || text == "0")
    val link = areas.ofWhole.fold(Vector.empty)(ofArea(_, Vector.empty))
    val around = if areas.ofWhole.isDefined then "a" else "span"
    val inside = PlainTree.opening(around, words.fold(link)(titled(link, _))) +
      PlainTree.opening("img", withPage) + PlainTree.closing(around) +
      name.fold(""): name =>
        PlainTree.opening("map", Vector(Attribute("name", name))) +
          parts.map(PlainTree.opening(OfPart, _)).mkString + PlainTree.closing("map")

    val kind = classOf(PlainTree.attribute(whole, "class").getOrElse(""), hasNone, sign)
    def attributes(element: Element) =
      val own = PlainTree.attributes(element)
      if element eq whole then changedIn(own, "class", kind) else own
    PlainTree.html(tree, attributes)(element => Option.when(element eq picture.link)(inside))

  /** The class of what stands around the picture. */
  private def classOf(own: String, hasNone: Boolean, sign: Option[String]): String =
    val all = s"$own noresize"
    // It has the class of a picture in a line of its own only because it was asked for as one.
    val kept = if hasNone then all else all.replace(" mw-halign-none", "").replace(HalignNone, "")
    (Php.trimmed(kept) +: sign.map(corner => s"mw-ext-imagemap-desc-$corner").toVector)
      .mkString(" ")

  private def titled(attributes: Vector[Attribute], text: String): Vector[Attribute] =
    changedIn(attributes, "title", text)

  private def changedIn(
      all: Vector[Attribute],
      name: String,
      value: String
  ): Vector[Attribute] =
    val at = all.indexWhere(_.name == name)
    if at < 0 then all :+ Attribute(name, value) else all.updated(at, Attribute(name, value))

  /** The attributes of a part, its `numbers` in the size of the picture. */
  private def ofPart(area: Area, scale: Double): Vector[Attribute] =
    val numbers = area.numbers.map(number => whole(PhpNumber.rounded(number * scale, 0)))
    // A rectangle is what a part is that says nothing.
    val shape = Option.unless(area.shape == Shape.Rectangle)(area.shape.name)
    val words = Option.when(area.words.nonEmpty)(Attribute("alt", area.words))
    ofArea(
      area,
      shape.map(Attribute("shape", _)).toVector ++
        (Attribute("coords", numbers.mkString(",")) +: words.toVector)
    )

  private def ofArea(area: Area, ofShape: Vector[Attribute]): Vector[Attribute] =
    val link = area.target match
      case Target.Page(title)  => Vector(Attribute("href", links.addressOf(title)))
      case Target.Web(address) =>
        web.relOf(address).map(one => Attribute(one.name, one.value)) ++
          Vector(Attribute("href", address), Attribute("class", "plainlinks"))
    link ++ ofShape ++ Option.when(area.words.nonEmpty)(Attribute("title", area.words))

  /** Counts where `area` leads to among the page's links. */
  private def record(area: Area): Unit = area.target match
    case Target.Web(address)                               => web.record(address)
    case Target.Page(title) if title.interwiki.isDefined   => ()
    case Target.Page(title) if title.ns == Namespace.Media =>
      pictures.record(FileName(title.text.value))
    case Target.Page(title) => holders.record(title)

private[html] object ImageMapHtml:

  /** A picture, the link around it, and all that shows it. */
  final private case class Picture(image: Element, link: Element, whole: Element)

  private val IsNone = Pattern.compile("(?:^|\\|)none(?:\\||\\z)")

  private val Thumb = "mw:File/Thumb"
  private val Framed = "mw:File/Frame"
  private val HalignNone = "mw-halign-none"
  private val OfPart = "area"

  /** What a page has for a map that cannot be made, with `message`, HTML. */
  def error(message: String): String = s"$Opening$message$Closing"
  val Opening: String = "<p class=\"error\">"
  val Closing: String = PlainTree.closing("p")

  // `(int)`, which keeps the last 64 bits of what is larger.
  private def whole(number: Double): Long =
    if number.isNaN || number.isInfinite then 0 else BigDecimal.exact(number).toBigInt.longValue

  private val NameLength = 16

  /** The name of the map with these parts: maps that are written the same have the same one. */
  private def nameOf(parts: Vector[Vector[Attribute]]): String =
    val written = parts.map: part =>
      s"<$OfPart${HtmlAttributes.written(part.map(one => Written(one.name, one.value)))}>\n"
    // MediaWiki writes this character as a code only when the page is ready.
    val text = written.mkString.replace("&#x338;", "\u0338")
    val hash = MessageDigest.getInstance("MD5").digest(text.getBytes(UTF_8))
    s"ImageMap_${HexFormat.of.formatHex(hash).take(NameLength)}"
