package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import ua.org.wikimedia.mediawiki4s.record.{FileFacts, FileKind}
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.Escapes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.{LinkHolders, LinkHtml, WebLinks}

/** The files of a page as it shows them. `unmarked` puts back what stands behind marks. */
final private[html] class Pictures(
    rules: FileRules,
    site: ExpansionSite,
    files: PageFiles,
    protocols: Protocols,
    titles: Titles,
    holders: LinkHolders,
    links: LinkHtml,
    web: WebLinks,
    unmarked: String => String
):

  private val words = FileWords(site.syntax.words)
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
        record(options.link)
        val written = options.frame match
          case Some(FileFrame.Manual(other)) if facts.isDefined =>
            replacement(other).map(html.replaced(facts.map(_.name).getOrElse(name), _, options))
          case _ => Some(facts.fold(html.missing(name, options))(html.shown(_, options)))
        written.map(_.replace('\n', ' '))

  /** The link to the file `name` itself with `inside`, HTML; `None` when nobody knows the file. */
  def linkTo(name: FileName, inside: String): Option[String] =
    files
      .show(name)
      .flatMap:
        case FileAnswer.Missing      => Some(html.linkToMissing(name, inside))
        case FileAnswer.Found(facts) =>
          rules.original(facts).map(html.linkTo(facts.name, _, inside))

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

  private def record(link: FileLink): Unit = link match
    case FileLink.Page(title)                    => holders.record(title)
    case FileLink.Web(address)                   => web.record(address)
    case FileLink.Description | FileLink.Nowhere => ()

  private final class Reader(val protocols: Protocols) extends FileOptions.Reader:
    def plain(html: String): String = AltText.of(unmarked(holders.words(html)))
    def title(name: String): Option[Title] =
      titles.read(if name.contains('%') then Escapes.percentDecoded(name) else name)
