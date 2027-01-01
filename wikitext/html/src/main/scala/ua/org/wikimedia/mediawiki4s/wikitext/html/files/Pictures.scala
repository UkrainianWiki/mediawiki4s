package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import ua.org.wikimedia.mediawiki4s.record.{FileFacts, FileKind}
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.AddressRules
import ua.org.wikimedia.mediawiki4s.wikitext.Escapes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.{LinkHolders, LinkHtml, WebLinks}

/** The files of a page as it shows them. `unmarked` puts back what stands behind marks. */
final private[html] class Pictures(
    rules: FileRules,
    site: ExpansionSite,
    words: FileWords,
    files: PageFiles,
    protocols: Protocols,
    titles: Titles,
    holders: LinkHolders,
    links: LinkHtml,
    web: WebLinks,
    unmarked: String => String
):

  private val html = FileHtml(rules, site, titles, links, web, holders.notices)
  private val reader = Reader(protocols)

  /** The files that the page shows or leads to. */
  def shown: Vector[FileName] = files.shown

  /** The files that `piece`, a link to a file, seems to show in its place. */
  def othersIn(piece: String): Vector[FileName] =
    FileOptions
      .parts(piece)
      .drop(1)
      .flatMap(part => words.manualOf(Php.trimmed(part.takeWhile(_ != ']'))))
      .map(reader.plain)
      .flatMap(fileCalled)

  /** The file `name` with the options `text`, in which the links are read; `None` when nobody knows
    * the file, or it is none that is shown as a picture.
    */
  def html(name: FileName, text: String): Option[String] =
    files
      .show(name)
      .flatMap:
        case FileAnswer.Missing      => Some(None)
        case FileAnswer.Found(facts) => Option.when(isPicture(facts))(Some(facts))
      .flatMap: facts =>
        val options = FileOptions.read(text, facts.map(_.kind), words, reader)
        val written = options.frame match
          case Some(FileFrame.Manual(other)) =>
            facts.map(file => replacement(other).map(html.replaced(file, _, options)))
          case _ => facts.map(file => Some(html.shown(file, options)))
        written.getOrElse(Some(html.missing(name, options))).map(_.replace('\n', ' '))

  /** Counts the file `name` among those of the page. */
  def record(name: FileName): Unit = files.record(name)

  /** The width and the height of the file `name` together, `None` when it is not there. */
  def sidesOf(name: FileName): Option[Long] =
    files.of(name).collect { case FileAnswer.Found(facts) => facts.width.toLong + facts.height }

  /** The link to the file `name` itself with `inside`, HTML; `None` when nobody knows the file. */
  def linkTo(name: FileName, inside: String): Option[String] =
    files
      .show(name)
      .flatMap:
        case FileAnswer.Missing      => Some(html.linkToMissing(name, inside))
        case FileAnswer.Found(facts) =>
          rules.original(facts).map(html.linkTo(facts.name, _, inside))

  /** What `line` of a gallery gives with its file in `text`, in which the links are read. */
  def asked(line: Gallery.Line, text: String): FileOptions =
    val kind = line.file
      .flatMap(files.of)
      .collect:
        case FileAnswer.Found(facts) if isPicture(facts) => facts.kind
    FileOptions.inGallery(text, kind, words, reader)

  /** The picture of `line` in a gallery that asks for the size `asked` and shows it `shrunk`. */
  def inGallery(
      line: Gallery.Line,
      options: FileOptions,
      asked: AskedSize,
      shrunk: Thumbnail => Thumbnail
  ): InGallery =
    line.file.map(files.show) match
      case None | Some(Some(FileAnswer.Missing)) =>
        val html = this.html.missingInGallery(line.title, asked, options)
        InGallery(line.title, Some(GalleryPicture(html, None, None)))
      case Some(Some(FileAnswer.Found(facts))) if isPicture(facts) =>
        val picture = html.thumbnail(facts, asked, options) match
          case None =>
            GalleryPicture(html.failedInGallery(facts, asked), None, asked.width)
          case Some(made) =>
            val shown = html.inGallery(facts, shrunk(made), options)
            GalleryPicture(shown, Some(made.width), None)
        InGallery(Title(Namespace.File, TitleText(facts.name.value)), Some(picture))
      case _ => InGallery(line.title, None)

  private def isPicture(facts: FileFacts): Boolean =
    facts.kind != FileKind.Other && rules.repositories.contains(facts.repository)

  /** The file called `name` that is shown for another, `Some(None)` when there is none. */
  private def replacement(name: String): Option[Option[FileFacts]] =
    fileCalled(name) match
      case None       => Some(None)
      case Some(file) =>
        files
          .of(file)
          .flatMap:
            case FileAnswer.Missing      => Some(None)
            case FileAnswer.Found(facts) => Option.when(isPicture(facts))(Some(facts))

  // `Title::makeTitleSafe`
  private def fileCalled(name: String): Option[FileName] =
    titles
      .nameOf(Namespace.File)
      .flatMap(prefix => titles.readPlain(s"$prefix:$name"))
      .filter(_.ns == Namespace.File)
      .map(title => FileName(title.text.value))

  private final class Reader(val protocols: Protocols) extends FileOptions.Reader:
    private val address = (protocols.pattern + AddressRules.Rest).r

    def isAddress(text: String): Boolean = address.matches(text)
    def plain(html: String): String = AltText.of(holders.wordsWith(html)(unmarked))
    def title(name: String): Option[Title] =
      titles.read(if name.contains('%') then Escapes.percentDecoded(name) else name)

    def record(link: FileLink): Unit = link match
      case FileLink.Page(title)                    => holders.recordOfPicture(title)
      case FileLink.Web(address)                   => web.record(address)
      case FileLink.Description | FileLink.Nowhere => ()

/** What a line of a gallery shows, `title` the page that it is about. There is no `picture` where
  * the file is not known.
  */
final private[html] case class InGallery(title: Title, picture: Option[GalleryPicture])

/** `width` is that of the picture that was made, `failedWidth` what was asked for one that was not.
  */
final private[html] case class GalleryPicture(
    html: String,
    width: Option[Long],
    failedWidth: Option[Long]
)
