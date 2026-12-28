package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import ua.org.wikimedia.mediawiki4s.record.{FileFacts, FileKind}
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, ExpansionSite, Notices, Titles, Urls}
import ua.org.wikimedia.mediawiki4s.wikitext.html.{Attribute, HtmlAttributes, LinkHtml, WebLinks}

/** Writes the files of a page (`Linker::makeImageLink` and `makeThumbLink2`). */
final private[html] class FileHtml(
    rules: FileRules,
    site: ExpansionSite,
    titles: Titles,
    links: LinkHtml,
    web: WebLinks,
    notices: Notices
):

  import FileHtml.*

  /** The picture of `file`. */
  def shown(file: FileFacts, options: FileOptions): String =
    val asked = askedSize(file, options)
    thumbnail(file, asked, options) match
      case None       => failed(file.name, asked, options, notices.text(BadSize))
      case Some(made) =>
        // The picture of a photo in its own size is the photo.
        val isOwnSize = options.frame.contains(FileFrame.Framed) && file.kind != FileKind.Svg
        val picture = if isOwnSize then made.copy(doubled = None) else made
        whole("", image(file.name, picture, options), options)

  /** The picture of `file` that is made for the size `asked`. */
  def thumbnail(file: FileFacts, asked: AskedSize, options: FileOptions): Option[Thumbnail] =
    val language = options.lang.getOrElse:
      if file.hasTextsIn(site.general.lang) then site.general.lang else FileRules.English
    rules.thumbnail(file, asked, language)

  /** The picture `made` of `file` in a gallery. */
  def inGallery(file: FileFacts, made: Thumbnail, options: FileOptions): String =
    val attributes = Vector("class" -> options.kind.getOrElse(""), "typeof" -> "mw:File")
    element("span", attributes, image(file.name, made, options))

  /** What stands there for `file`, of which no picture of the size `asked` is made. */
  def failedInGallery(file: FileFacts, asked: AskedSize): String =
    element("span", Failure, linkToFailed(file.name, asked, notices.text(BadSize)))

  /** What stands there for `title`, which is no file or one that is not there. */
  def missingInGallery(title: Title, asked: AskedSize, options: FileOptions): String =
    val (_, name) = links.target(Gallery.named(title))
    val label = options.alt.filter(_.nonEmpty).getOrElse(name)
    val file = FileName(title.text.value)
    element("span", Failure, uploadLink(file, name, broken(label, asked)))

  /** The picture of `other`, when there is one, for `file`. */
  def replaced(file: FileFacts, other: Option[FileFacts], options: FileOptions): String =
    other.flatMap(own => rules.thumbnail(own, ownSize(own), FileRules.English)) match
      case None =>
        failed(file.name, askedSize(file, options), options, notices.text(NoThumbnail, ""))
      case Some(made) => whole("", image(file.name, made.copy(doubled = None), options), options)

  private def ownSize(file: FileFacts) = AskedSize(Some(file.width.toLong), None)

  /** What stands for the file `name`, which is not there. */
  def missing(name: FileName, options: FileOptions): String =
    val width =
      if options.hasVisibleCaption then options.size.width.orElse(Some(noWidth(options)))
      else options.size.width
    val label = options.alt.filter(_.nonEmpty).getOrElse(titleOf(name))
    val size = AskedSize(width, options.size.height)
    whole(Failed, uploadLink(name, titleOf(name), broken(label, size)), options)

  /** A link with `inside` to the original of the file `name` at `address`. */
  def linkTo(name: FileName, address: String, inside: String): String =
    element(
      "a",
      Vector("href" -> address, "class" -> "internal", "title" -> name.value),
      orName(name, inside)
    )

  def linkToMissing(name: FileName, inside: String): String =
    uploadLink(name, name.value, orName(name, inside))

  private def orName(name: FileName, inside: String): String =
    if inside.isEmpty then Escaping.html(name.value) else inside

  // `Linker::getUploadUrl`
  private def uploadLink(name: FileName, title: String, inside: String): String =
    val file = s"wpDestFile=${Urls.ofPage(name.value)}"
    val address = rules.uploadPage match
      case Some(page) => s"$page${if page.contains('?') then "&" else "?"}$file"
      case None       =>
        val special = Title(Namespace.Special, TitleText("Upload"))
        Urls.local(titles.format(special), file, site.general)
    element("a", Vector("href" -> address, "class" -> "new", "title" -> title), inside)

  private def failed(name: FileName, size: AskedSize, options: FileOptions, label: String): String =
    whole(Failed, linkToFailed(name, size, label), options)

  private def linkToFailed(name: FileName, size: AskedSize, label: String): String =
    val (address, title) = links.target(pageOf(name))
    element("a", Vector("href" -> address, "title" -> title), broken(label, size))

  private def broken(label: String, size: AskedSize): String =
    val attributes = Vector("class" -> s"$OfFile mw-broken-media") ++
      size.width.map("data-width" -> _.toString) ++ size.height.map("data-height" -> _.toString)
    // `Html::element`
    element("span", attributes, label.replace("&", "&amp;").replace("<", "&lt;"))

  /** The size to ask for: as the page says, else by how the picture stands in the page. */
  private def askedSize(file: FileFacts, options: FileOptions): AskedSize =
    val isDrawing = file.kind == FileKind.Svg
    val height = options.size.height
    val own = file.width.toLong
    val widest = if height.isDefined && isDrawing then rules.largestDrawing.toLong else own
    val usual =
      if options.frame.isEmpty || height.isDefined then widest
      else if isDrawing then usualWidth(options)
      else usualWidth(options).min(own)
    val width = options.size.width.getOrElse(usual)
    options.frame match
      case Some(FileFrame.Framed)    => AskedSize(Some(own), height.filter(_ => isDrawing))
      case Some(FileFrame.Manual(_)) => AskedSize(Some(orNoWidth(width, options)), height)
      case Some(frame)               =>
        val some = if frame == FileFrame.Thumb then orNoWidth(width, options) else width
        AskedSize(Some(if isDrawing then some else some.min(own)), height)
      case None => AskedSize(Some(width), height)

  private def orNoWidth(width: Long, options: FileOptions): Long =
    if width == 0 then noWidth(options) else width

  /** The width of a picture that is given none: narrower when it is `upright`, by tens. */
  private def usualWidth(options: FileOptions): Long =
    options.upright.fold(rules.defaultWidth.toLong): _ =>
      // A number may be without an end (`1e999`).
      val wide = (rules.defaultWidth * factor(options).toDouble).max(-Widest).min(Widest)
      val tens = BigDecimal(wide / Ten)
      (tens.setScale(0, BigDecimal.RoundingMode.HALF_UP) * Ten).toLong

  /** The number of `upright` as it is written, that of the wiki when there is none. */
  private def factor(options: FileOptions): String =
    options.upright.flatten.filter(_.trim.toDouble != 0).getOrElse(Upright)

  private def noWidth(options: FileOptions): Long =
    if options.upright.isDefined then NoWidthUpright else NoWidth

  private def isDefaultSize(options: FileOptions): Boolean =
    options.size.isEmpty && !options.frame.exists:
      case FileFrame.Framed | FileFrame.Manual(_) => true
      case FileFrame.Thumb | FileFrame.Frameless  => false

  /** The `inside` in what stands around a file. */
  private def whole(error: String, inside: String, options: FileOptions): String =
    val place = options.side
      .map(side => s"mw-halign-$side")
      .orElse:
        val line = options.line.filterNot(_ => options.hasVisibleCaption)
        line.map(one => s"mw-valign-${one.replace('_', '-')}")
    val border = Option.when(options.hasBorder && !options.hasVisibleCaption)("mw-image-border")
    val size = Option.when(isDefaultSize(options))("mw-default-size")
    val classes = Vector(size, place, border, options.kind).flatten.mkString(" ")
    val kind = options.frame.fold(""):
      case FileFrame.Framed    => "/Frame"
      case FileFrame.Frameless => "/Frameless"
      case _                   => "/Thumb"
    val attributes = Vector("class" -> classes, "typeof" -> s"${error}mw:File$kind")
    if options.side.isEmpty && !options.hasVisibleCaption then element("span", attributes, inside)
    else element("figure", attributes, s"$inside<figcaption>${options.caption}</figcaption>")

  /** The picture `made` of the file `name` in its link. */
  private def image(name: FileName, made: Thumbnail, options: FileOptions): String =
    val query = options.lang.fold("")(language => s"lang=${Urls.percent(language, "-_.")}")
    val description = Urls.local(titleOf(name), query, site.general)
    val isManual = options.frame.exists:
      case FileFrame.Manual(_) => true
      case _                   => false
    val isThumb = options.hasVisibleCaption && !options.frame.contains(FileFrame.Framed)
    val isDescribed = options.link == FileLink.Description && !isManual
    val isUpright = options.upright.isDefined && isDefaultSize(options) && options.frame.isDefined
    val attributes = Vector(
      options.alt.map("alt" -> _),
      Option.when(isThumb && !isDescribed)("resource" -> pageFor(name, query)),
      Some("src" -> made.url),
      Some("decoding" -> "async"),
      Some("loading" -> "lazy"),
      Some("width" -> made.width.toString),
      Some("height" -> made.height.toString),
      Option.when(isUpright)("style" -> s"--mw-file-upright: ${factor(options)}".trim),
      Some("class" -> (if isUpright then s"$OfFile mw-file-upright" else OfFile)),
      made.doubled.map(url => "srcset" -> s"$url 2x")
    ).flatten
    val picture = s"<img${written(attributes)} />"
    val title = Option.unless(isNothing(options.title))(options.title)
    options.link match
      case FileLink.Web(address) =>
        val told = title.map("title" -> _).toVector
        val rel = web.relOf(address).map(one => one.name -> one.value)
        element("a", ("href" -> address) +: (told ++ rel), picture)
      case FileLink.Page(page) =>
        val (address, name) = links.target(page)
        element("a", Vector("href" -> address, "title" -> title.getOrElse(name)), picture)
      case FileLink.Nowhere => element("span", title.map("title" -> _).toVector, picture)
      case FileLink.Description if isManual =>
        element("a", Vector("href" -> description, "title" -> titleOf(name)), picture)
      case FileLink.Description =>
        val told = title.map("title" -> _).toVector
        val link = Vector("href" -> description, "class" -> "mw-file-description")
        element("a", link ++ told, picture)

  /** The page of the file, with `query` put after its usual address (`wfAppendQuery`). */
  private def pageFor(name: FileName, query: String): String =
    val page = Urls.local(titleOf(name), "", site.general)
    if query.isEmpty then page else s"$page${if page.contains('?') then "&" else "?"}$query"

  private def pageOf(name: FileName): Title = Title(Namespace.File, TitleText(name.value))
  private def titleOf(name: FileName): String = titles.format(pageOf(name))

private[html] object FileHtml:

  private val OfFile = "mw-file-element"
  private val Failed = "mw:Error "
  private val Failure = Vector("typeof" -> s"${Failed}mw:File")
  private val BadSize = "thumbnail_invalid_params"
  private val NoThumbnail = "thumbnail_error"

  /** `$wgThumbUpright`, how much narrower an `upright` picture is. */
  private val Upright = "0.75"
  private val Ten = 10

  /** No picture is asked wider: more is as good as this. */
  private val Widest = 1e9

  /** How wide a file under which its caption stands is when nothing tells it. */
  private val NoWidth = 180L
  private val NoWidthUpright = 130L

  /** PHP takes a `0` for nothing. */
  private def isNothing(text: String): Boolean = text.isEmpty || text == "0"

  private def element(name: String, attributes: Vector[(String, String)], inside: String): String =
    s"<$name${written(attributes)}>$inside</$name>"

  private def written(attributes: Vector[(String, String)]): String =
    HtmlAttributes.written(attributes.map(Attribute(_, _)))
