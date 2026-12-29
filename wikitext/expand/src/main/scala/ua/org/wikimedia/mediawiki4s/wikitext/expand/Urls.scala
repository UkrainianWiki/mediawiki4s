package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.lang.Byte as JByte
import java.nio.charset.StandardCharsets.UTF_8
import java.util.HexFormat

import ua.org.wikimedia.mediawiki4s.title.{Namespace, SiteInfo, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.Escapes

/** Addresses of pages, and texts as they stand in an address. */
private[wikitext] object Urls:

  /** An address of a page, with the query that follows it. */
  private type Address = (Title, String, Run) => String

  private val OfPage: Map[String, Address] =
    Map("localurl" -> local, "fullurl" -> full, "canonicalurl" -> canonical)

  val ById: Map[String, PlainCall => Result] =
    OfPage.flatMap: (id, address) =>
      Map(
        id -> ((call: PlainCall) => written(call, address)(identity)),
        s"${id}e" -> ((call: PlainCall) => written(call, address)(Escaping.html))
      )
    ++ Map(
      "urlencode" -> ((call: PlainCall) => Result.Text(encoded(call))),
      "anchorencode" -> ((call: PlainCall) =>
        Result.Text(Anchors.inAttribute(call.first, call.run))
      )
    )

  val Variables: Map[String, Run => String] = Map(
    "server" -> (_.site.general.server),
    "servername" -> (run => HostOf.findFirstMatchIn(run.site.general.server).fold("")(_.group(1))),
    "scriptpath" -> (_.site.general.scriptpath),
    "articlepath" -> (_.site.general.articlepath)
  )

  /** The address that `{{function:text|query}}` gives, `None` when `text` is no title. */
  def of(function: String, text: String, query: String, run: Run): Option[String] =
    titleOf(text, run.titles).map(addressOf(_, query, OfPage(function), run))

  /** The address of `title` as the function `function` writes it, one of `Media:` too. */
  def ofTitle(function: String, title: Title, query: String, run: Run): String =
    OfPage(function)(title, query, run)

  /** The full address of the page itself. */
  def ofPage(run: Run): String = full(run.page, "", run)

  private val HostOf = "^(?:[A-Za-z][A-Za-z0-9+.-]*+:)?+//([^/:]++)".r

  /** `name`, a page's, as it stands in an address (`wfUrlencode`). */
  def ofPage(name: String): String = percent(name.replace(' ', '_'), "-_.~;@$!*(),/:")

  private val Hex = HexFormat.of.withUpperCase

  /** The bytes of `text` as `%XX`, but for letters, digits and those of `kept`. */
  def percent(text: String, kept: String): String =
    val out = StringBuilder()
    text
      .getBytes(UTF_8)
      .foreach: byte =>
        val char = JByte.toUnsignedInt(byte).toChar
        if isPlain(char) || kept.indexOf(char) >= 0 then out += char
        else out += '%' ++= Hex.toHexDigits(byte)
    out.toString

  private def isPlain(char: Char): Boolean =
    (char >= 'a' && char <= 'z') || (char >= 'A' && char <= 'Z') || (char >= '0' && char <= '9')

  /** `{{urlencode:}}`: as in a query unless its second argument says otherwise. */
  private def encoded(call: PlainCall): String =
    val text = Marks.removed(call.first)
    def isWord(id: String) = call.run.site.syntax.isWord(id, call(1))
    if isWord("url_wiki") then ofPage(text)
    else if isWord("url_path") then percent(text, "-_.~")
    else percent(text, "-_. ").replace(' ', '+')

  private def written(call: PlainCall, address: Address)(write: String => String): Result =
    titleOf(call.first, call.run.titles) match
      case None        => Result.NotFound
      case Some(title) => Result.Text(write(addressOf(title, call(1), address, call.run)))

  private def addressOf(title: Title, query: String, address: Address, run: Run): String =
    val page = if title.ns == Namespace.Media then Title(Namespace.File, title.text) else title
    address(page, query, run)

  /** The title that `text` names, or that it names once it is read as a part of an address. */
  private def titleOf(text: String, titles: Titles): Option[Title] =
    titles.read(text).orElse(titles.readPlain(Escapes.percentDecoded(text.replace('+', ' '))))

  private def local(title: Title, query: String, run: Run): String =
    title.interwiki.map(run.site.otherWiki) match
      case None       => local(run.titles.format(title), query, run.site.general)
      case Some(wiki) => withQuery(wiki.ownUrl.replace("$1", ofPage(title.text.value)), query)

  /** `address` with `query` before the part that it names (`wfAppendQuery`). */
  def withQuery(address: String, query: String): String =
    if query.isEmpty then address
    else
      val (page, part) = address.span(_ != '#')
      s"$page${if page.contains('?') then "&" else "?"}$query$part"

  /** The address of the page called `name` on its own wiki. */
  def local(name: String, query: String, general: SiteInfo.General): String =
    val page = ofPage(name)
    val address =
      if query.isEmpty then general.articlepath.replace("$1", page)
      else s"${general.scriptpath}/index.php?title=$page&${if query == "-" then "" else query}"
    if address.startsWith("//") then s"/%2F${address.stripPrefix("//")}" else address

  private def full(title: Title, query: String, run: Run): String =
    val address = local(title, query, run)
    title.interwiki.map(run.site.otherWiki) match
      case None       => run.site.general.server + address + section(title)(Anchors.id)
      case Some(wiki) =>
        val anchor = if wiki.local then Anchors.id else Anchors.legacyAttribute
        // `UrlUtils::expand` leaves out a query with nothing in it.
        address.stripSuffix("?") + section(title)(anchor)

  /** The same with the protocol of the wiki's own address, when `server` has none. */
  private def canonical(title: Title, query: String, run: Run): String =
    val address = full(title, query, run)
    if address.startsWith("//") then run.site.general.base.takeWhile(_ != '/') + address
    else address

  private def section(title: Title)(anchor: String => String): String =
    title.fragment.filterNot(_.isEmpty).fold("")(name => s"#${anchor(name)}")
