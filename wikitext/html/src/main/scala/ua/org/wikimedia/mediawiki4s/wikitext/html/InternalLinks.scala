package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.Quotes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExpansionSite, Marks, Protocols, Titles}
import ua.org.wikimedia.mediawiki4s.wikitext.html.files.Pictures

/** The links of the page `page` in double brackets (`Parser::handleInternalLinks2`). `setAside`
  * keeps HTML from the steps that follow and gives the mark that stands for it, `external` writes
  * the links to the web of a text.
  */
final private[html] class InternalLinks(
    page: Title,
    site: ExpansionSite,
    rules: LinkRules,
    protocols: Protocols,
    titles: Titles,
    holders: LinkHolders,
    pictures: Pictures,
    external: String => String,
    setAside: String => String
):

  import InternalLinks.*

  private val html = LinkHtml(site, rules, titles, holders.notices)
  private val isTalk = page.subject.ns != page.ns
  private val languages = mutable.LinkedHashMap.empty[String, LanguageLink]
  private val categories = mutable.LinkedHashMap.empty[CategoryName, PageCategory]
  private val ofPictures = mutable.LinkedHashSet.empty[Met]

  /** Where the page leads to, `web` the addresses outside the wiki. */
  def linksWith(web: Vector[String]): PageLinks =
    PageLinks(
      holders.pages,
      languages.values.toVector,
      categories.values.toVector,
      holders.wikis,
      web,
      pictures.shown
    )

  /** The files that the page shows and that are not known, and what is not known of the pages that
    * pictures lead to.
    */
  def problems: Vector[Met] = ofPictures.toVector

  /** The files that `text` seems to show, by a look at what follows each `[[`: a file that is not
    * closed there has its other options after the links in its caption.
    */
  def filesIn(text: String): Vector[FileName] =
    @tailrec def from(open: Int, isInFile: Boolean, so: Vector[FileName]): Vector[FileName] =
      if open < 0 || open >= text.length then so
      else
        val piece = Piece(text, open + Open.length)
        pictureIn(piece) match
          case Some(link) =>
            val named = FileName(link.title.text.value) +: pictures.othersIn(piece.text)
            from(piece.end, isInFile || link.trail.isEmpty, so ++ named)
          case None if isInFile =>
            from(piece.end, !piece.closesTwo, so ++ pictures.othersIn(piece.text))
          case None => from(piece.end, isInFile, so)
    from(text.indexOf(Open), false, Vector.empty)

  /** Only a name with a prefix is a file's, whose `:` may be written by its code. */
  private def pictureIn(piece: Piece): Option[Link] =
    if !piece.text.exists(Prefixing.contains) then None else linkOf(piece.text).filter(isPicture)

  private def isPicture(link: Link): Boolean =
    link.isPlaced && isIn(link.title, Namespace.File) || isIn(link.title, Namespace.Media)

  /** Reads `text`, whose first `[[` is the page's one of number `number`. */
  def read(text: String, number: Int): String =
    val first = text.indexOf(Open)
    if first < 0 then text
    else
      val out = LinkBuffer(text.substring(0, first), rules)

      /** Reads the pieces from the one after the `[[` at `open` on. No file that begins before
        * `unclosed` ends before it.
        */
      @tailrec def from(open: Int, unclosed: Int, number: Int): Unit =
        if open < text.length then
          val piece = Piece(text, open + Open.length)
          val next = one(piece, unclosed, number, out)
          val passed = opens(text, piece.end, next.at)
          from(next.at, next.unclosed, number + 1 + passed)
      from(first, 0, number)
      out.result

  /** Writes the link of `piece` to `out`, and tells where the next `[[` is to be read. */
  private def one(piece: Piece, unclosed: Int, number: Int, out: LinkBuffer): Next =
    val after = Next(piece.end, unclosed)
    linkOf(piece.text) match
      case None =>
        out += Open
        out += piece.text
        after
      case Some(link) =>
        link.trail match
          case Some(trail) =>
            closed(link, piece.text.dropRight(trail.length), trail, number, out)
            after
          case None if !link.isFile =>
            out += s"$Open${link.name}|${link.words}"
            after
          case None =>
            endOfFile(piece, unclosed) match
              case FileEnd.At(end, pieceEnd) =>
                val whole = piece.source.substring(piece.start, end)
                val words = link.words + piece.source.substring(piece.end, end)
                val trail = piece.source.substring(end + Close.length, pieceEnd)
                closed(link.copy(words = words), s"$whole$Close", trail, number, out)
                Next(pieceEnd, unclosed)
              case FileEnd.Never(before) =>
                out += s"$Open${link.name}|${link.words}"
                Next(piece.end, before)

  private def linkOf(piece: String): Option[Link] =
    for
      written <- LinkText.read(piece)
      origin = written.target.dropWhile(_ == ' ')
      if !protocols.begins(origin)
      target = titles.linkOnPage(page, origin)
      (title, isThisWiki) <- titleOf(target.name)
      words = if written.words.isEmpty then target.words.getOrElse("") else written.words
    yield Link(target.name, title, words, written.trail, origin.startsWith(":"), isThisWiki)

  /** The title that `name` names, and whether a prefix that leads to this wiki stood before it. */
  private def titleOf(name: String): Option[(Title, Boolean)] =
    titles.read(name).flatMap(withoutOwnPrefix(_, false))

  @tailrec private def withoutOwnPrefix(
      title: Title,
      isThisWiki: Boolean
  ): Option[(Title, Boolean)] =
    if !title.interwiki.flatMap(rules.otherWikis.get).exists(_.isThisWiki) then
      // `[[de::A]]` is `A` of the other wiki.
      val text = title.text.value
      val isAfterColon = title.interwiki.isDefined && text.startsWith(":")
      val named = if isAfterColon then title.copy(text = TitleText(text.drop(1).trim)) else title
      Some((named, isThisWiki))
    else
      val name = title.text.value + title.fragment.fold("")(part => s"#$part")
      val here =
        if name.isEmpty then titles.parsed(site.general.mainpage)
        else Option.unless(name.startsWith(":"))(name).flatMap(titles.readPlain)
      here match
        case None        => None
        case Some(found) => withoutOwnPrefix(found, true)

  /** Where the file that begins in `piece` ends: after the links in its caption, each of which has
    * a `]]` of its own.
    */
  private def endOfFile(piece: Piece, unclosed: Int): FileEnd =
    @tailrec def from(open: Int): FileEnd =
      if open >= piece.source.length then FileEnd.Never(piece.source.length)
      else
        val next = Piece(piece.source, open + Open.length)
        next.close(next.start) match
          case None        => FileEnd.Never(next.end)
          case Some(first) =>
            next.close(first + Close.length) match
              case Some(second) => FileEnd.At(second, next.end)
              case None         => from(next.end)
    if piece.start < unclosed then FileEnd.Never(unclosed) else from(piece.end)

  /** Writes a whole link, which the page has as `[[` and `written`, and the `trail` after it. */
  private def closed(
      link: Link,
      written: String,
      trail: String,
      number: Int,
      out: LinkBuffer
  ): Unit =
    val title = link.title
    if link.isPlaced && isLanguage(title) then
      title.interwiki.foreach: prefix =>
        val target = LanguageLink(prefix, title.text, title.fragment.filter(_.nonEmpty))
        languages.getOrElseUpdate(prefix, target)
      out.dropLines()
      out += trail
    else if link.isPlaced && isIn(title, Namespace.Category) then
      val name = CategoryName(title.text.value)
      val key = Option.when(link.words.nonEmpty)(Marks.removed(Quotes.html(link.words)))
      categories(name) = PageCategory(name, key)
      out.dropLines()
      out += trail
    else if isPicture(link) then
      out += fileOf(link, number).fold {
        ofPictures += Met(Kind.NoFile(FileName(title.text.value)), number)
        setAside(CoreTags.unsupported(s"$Open$written"))
      }(protocols.shielded)
      ofPictures ++= holders.takeNotListed().map(Met(_, number))
      out += trail
    else placed(link, trail, number, out)

  /** The picture of a file, or the link to it; `None` when it cannot be shown. */
  private def fileOf(link: Link, number: Int): Option[String] =
    val name = FileName(link.title.text.value)
    if link.title.ns == Namespace.Media then pictures.linkTo(name, wordsOf(link))
    else
      // Its caption and all else that it is given is read first, as the links there are the page's.
      val inside = external(Quotes.html(link.words))
      pictures.html(name, if inside.contains(Open) then read(inside, number + 1) else inside)

  private def wordsOf(link: Link): String =
    if link.words.nonEmpty then Quotes.html(link.words)
    else if link.isForced then link.name.substring(1)
    else link.name

  /** The letters right after a link belong to its words. */
  private def placed(link: Link, trail: String, number: Int, out: LinkBuffer): Unit =
    val title = link.title
    val (letters, rest) = trail.splitAt(rules.trailOf(trail))
    val words = wordsOf(link) + letters
    if title.copy(fragment = None) == page.copy(fragment = None) then
      out += html.toItself(title, words)
    else
      val inside = out.takePrefix() + words
      val isSection = title.interwiki.isEmpty && title.text.value.isEmpty
      out += (if isSection then protocols.shielded(html.toPage(title, inside, Look.Plain))
              else holders.add(title, inside, number))
    out += rest

  private def isIn(title: Title, namespace: Namespace): Boolean =
    title.interwiki.isEmpty && title.ns == namespace

  private def isLanguage(title: Title): Boolean =
    !isTalk && title.interwiki.flatMap(rules.otherWikis.get).exists(_.isLanguage)

private[html] object InternalLinks:

  private val Open = "[["
  private val Close = "]]"

  /** `:`, and the characters by which a code begins that may be one. */
  private val Prefixing = ":%&"

  /** How many `[[` stand in `text` between two places. */
  private def opens(text: String, from: Int, until: Int): Int =
    @tailrec def count(at: Int, so: Int): Int =
      val next = if at < until then text.indexOf(Open, at) else -1
      if next < 0 || next >= until then so else count(next + Open.length, so + 1)
    count(from, 0)

  /** A link as it is read.
    *
    * @param name
    *   what its target names, from the page it is on
    * @param words
    *   empty when it has none of its own
    * @param trail
    *   what follows it up to the next `[[`; `None` when it is not closed
    * @param isForced
    *   whether it has a `:` before it, so that it is a link whatever it names
    */
  final private case class Link(
      name: String,
      title: Title,
      words: String,
      trail: Option[String],
      isForced: Boolean,
      isThisWiki: Boolean
  ):
    /** Whether a category, a file or a language does not stand where it is written. */
    def isPlaced: Boolean = !isForced && !isThisWiki

    def isFile: Boolean = !isForced && title.interwiki.isEmpty && title.ns == Namespace.File

  /** Where to read on, and before which place no file ends that begins before it. */
  final private case class Next(at: Int, unclosed: Int)

  /** What stands in `source` from `start` to the next `[[`. */
  final private class Piece(val source: String, val start: Int):
    val end: Int =
      val next = source.indexOf(Open, start)
      if next < 0 then source.length else next

    lazy val text: String = source.substring(start, end)

    /** The first `]]` from `from` on. */
    def close(from: Int): Option[Int] =
      Some(source.indexOf(Close, from)).filter(at => at >= 0 && at < end)

    /** Whether it closes a link and what the link stands in. */
    def closesTwo: Boolean = close(start).flatMap(first => close(first + Close.length)).isDefined

  private enum FileEnd:
    /** The `]]` of the file is at `close`, in the piece that ends at `end`. */
    case At(close: Int, end: Int)

    /** The file has no end, nor has any that begins before `before`. */
    case Never(before: Int)
