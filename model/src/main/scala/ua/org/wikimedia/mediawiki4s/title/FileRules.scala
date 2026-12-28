package ua.org.wikimedia.mediawiki4s.title

import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.{HexFormat, Locale}

import ua.org.wikimedia.mediawiki4s.record.{FileFacts, FileKind}

/** Where a wiki has its files and in which sizes it shows them. `wiki.site.fileRules` asks a wiki
  * for its own.
  *
  * @param repositories
  *   the places of files by their names: `local` the wiki's own
  * @param defaultWidth
  *   how wide a picture is for which a page asks no size
  * @param largestDrawing
  *   how long the shorter side of the picture of a drawing (SVG) is at most
  * @param uploadPage
  *   the address of the page where a missing file is uploaded, when it is not the wiki's own
  *   `Special:Upload`. No wiki tells it.
  */
final case class FileRules(
    repositories: Map[String, FileRepository],
    defaultWidth: Int,
    largestDrawing: Int,
    uploadPage: Option[String]
):

  /** The picture of `file` for the size that a page asks: as MediaWiki has it, the width and the
    * height are those of the picture in the page, and the address may be that of a larger one.
    * `None` for a file that is not shown as a picture or has no size, for one of a place that is
    * not in `repositories`, and for a width under 1. The original is given, stretched, for a photo
    * that is asked wider than it is.
    *
    * @param language
    *   the language of the texts of a drawing, whether it has texts in it or not
    *   (`FileFacts.hasTextsIn`); `en` when none is asked for
    */
  def thumbnail(
      file: FileFacts,
      asked: AskedSize,
      language: String
  ): Option[Thumbnail] =
    val width = asked.width.getOrElse:
      if asked.height.isDefined && file.kind == FileKind.Svg then largestDrawing.toLong
      else file.width.toLong
    val box = Box(width.min(FileRules.MostAsked), asked.height.map(_.min(FileRules.MostAsked)))
    for
      place <- repositories.get(file.repository)
      if file.kind != FileKind.Other && file.width > 0 && file.height >= 0 && box.width > 0
      shown = box.fitted(file)
      prefix = prefixOf(file, language)
      url = address(place, file, shown.width, prefix)
      twice = address(place, file, box.doubled.fitted(file).width, prefix)
    yield Thumbnail(url, shown.width, shown.height, Option.when(twice != url)(twice))

  /** The address of `file` itself, `None` for one of a place that is not in `repositories`. */
  def original(file: FileFacts): Option[String] =
    repositories.get(file.repository).map(place => s"${place.url}/${FileRules.path(file)}")

  /** English is what every drawing has, so nothing tells it. */
  private def prefixOf(file: FileFacts, language: String): String =
    if file.kind != FileKind.Svg || language == FileRules.English then ""
    else s"lang${language.toLowerCase(Locale.ROOT)}-"

  /** The address of the picture that is made for one `shown` pixels wide. */
  private def address(
      place: FileRepository,
      file: FileFacts,
      shown: Long,
      prefix: String
  ): String =
    val name = FileRules.nameOf(file)
    val path = FileRules.path(file)
    val made = madeWidth(place, file, shown)
    if file.kind != FileKind.Svg && made >= file.width then s"${place.url}/$path"
    else
      val ending = if file.kind == FileKind.Svg then ".png" else ""
      s"${place.thumbUrl}/$path/$prefix${made}px-${FileRules.encoded(place.nameInThumbnail(name))}$ending"

  // `ImageHandler::getSteppedThumbWidth`, `SvgHandler::normaliseParamsInternal`
  private def madeWidth(place: FileRepository, file: FileFacts, shown: Long): Long =
    val isDrawing = file.kind == FileKind.Svg
    val stepped = place.widths
      .find(step => step >= shown || (step > file.width && !isDrawing))
      .map(step => if step > file.width && !isDrawing then file.width.toLong else step.toLong)
      .orElse(place.widths.lastOption.map(_.toLong))
      .getOrElse(shown)
    if !isDrawing then stepped
    else
      val height = FileRules.scaled(file.height, stepped, file.width)
      if stepped <= height then stepped.min(largestDrawing)
      else if height > largestDrawing then FileRules.scaled(file.width, largestDrawing, file.height)
      else stepped

/** Where the files of a place are, and how pictures are made of them there.
  *
  * @param url
  *   where the originals are, without a slash at the end
  * @param thumbUrl
  *   where the pictures made of them are, without one too
  * @param widths
  *   the only widths in which pictures are made, from the smallest; empty where any is. The browser
  *   makes such a picture smaller.
  * @param longestName
  *   the bytes that a name of a file may have to be in the name of its thumbnail
  */
final case class FileRepository(
    url: String,
    thumbUrl: String,
    widths: Vector[Int],
    longestName: Int
):

  // `FileRepo::nameForThumb`
  private[title] def nameInThumbnail(name: String): String =
    if name.getBytes(UTF_8).length <= longestName then name
    else
      val extension = name.drop(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)
      s"thumbnail.$extension"

object FileRepository:

  /** One that makes pictures as MediaWiki comes: in any width. */
  def apply(url: String, thumbUrl: String): FileRepository =
    FileRepository(url, thumbUrl, Vector.empty, FileRules.LongestName)

  /** One on the servers of Wikimedia, which make pictures in a few widths alone. */
  def ofWikimedia(url: String, thumbUrl: String): FileRepository =
    FileRepository(url, thumbUrl, FileRules.WikimediaWidths, FileRules.WikimediaLongestName)

/** The size in pixels that a page asks for a picture (`100x50px`), which keeps its shape: it is as
  * large as fits in both.
  */
final case class AskedSize(width: Option[Long], height: Option[Long])

/** A picture in a page: its address, its size there, and the address of one for screens with twice
  * as many pixels, when that is another.
  */
final case class Thumbnail(url: String, width: Long, height: Long, doubled: Option[String])

object FileRules:

  /** The widths in which Wikimedia's wikis make pictures (`$wgThumbnailSteps`). */
  val WikimediaWidths: Vector[Int] =
    Vector(20, 40, 60, 120, 250, 330, 500, 960, 1280, 1920, 3840)

  /** `$wgSVGMaxSize` of Wikimedia's wikis. */
  val WikimediaLargestDrawing: Int = 4096

  /** `abbrvThreshold` of the repositories of Wikimedia's wikis. */
  val WikimediaLongestName: Int = 160

  /** `$wgSVGMaxSize` as MediaWiki comes. */
  val LargestDrawing: Int = 5120

  /** `abbrvThreshold` as MediaWiki comes. */
  val LongestName: Int = 255

  /** The language of a drawing's texts when none is asked for. */
  val English: String = "en"

  /** More is taken as so many: the numbers with which it is multiplied then stay whole ones. */
  private[title] val MostAsked = 1_000_000_000L

  /** `other` made as much longer or shorter as `side` is made `asked` (`File::scaleHeight`). */
  private[title] def scaled(other: Long, asked: Long, side: Long): Long =
    val whole = other * asked
    // Halves go up.
    if side == 0 then 0 else (whole + whole + side) / (side + side)

  private def nameOf(file: FileFacts): String = file.name.value.replace(' ', '_')

  /** Where `file` lies in its place. */
  private def path(file: FileFacts): String =
    val name = nameOf(file)
    s"${folders(name)}/${encoded(name)}"

  /** The folders of a file by its name, as `a/a9`. */
  private def folders(name: String): String =
    val hash = MessageDigest.getInstance("MD5").digest(name.getBytes(UTF_8))
    val first = HexFormat.of().toHexDigits(hash.head)
    s"${first.head}/$first"

  /** `name` as PHP's `rawurlencode` writes it. */
  private def encoded(name: String): String =
    URLEncoder.encode(name, UTF_8).replace("+", "%20").replace("*", "%2A").replace("%7E", "~")

/** A size asked for, both sides at most `FileRules.MostAsked`. */
private final case class Box(width: Long, height: Option[Long]):

  def doubled: Box = Box(width + width, height.map(most => most + most))

  /** The size in which `file` fits (`ImageHandler::normaliseParams`). */
  def fitted(file: FileFacts): Shown =
    height.filter(most => width * file.height > most * file.width) match
      case Some(most) => Shown(widthFor(file, most).max(1), most)
      case None       => Shown(width, FileRules.scaled(file.height, width, file.width))

  // `MediaHandler::fitBoxWidth`
  private def widthFor(file: FileFacts, most: Long): Long =
    val ideal = file.width * most
    val up = Math.ceilDiv(ideal, file.height.toLong)
    if FileRules.scaled(file.height, up, file.width) > most then ideal / file.height else up

private final case class Shown(width: Long, height: Long)
