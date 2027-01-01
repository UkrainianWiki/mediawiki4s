package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.text.Normalizer

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.{Escapes, LinkTarget, Redirects, WikiSyntax}

/** What a link names, seen from the page that it is on, and the words that it gets when it has none
  * of its own: `[[/a/]]` is `a`. `None` for the name itself.
  */
private[wikitext] final case class LinkOnPage(name: String, words: Option[String])

/** Reads the titles that a text of a page names (`Title::newFromText`). `ofThisWiki` are the
  * prefixes that lead to this wiki itself, which are no part of a title, and `mainPage` what one of
  * them alone names.
  */
private[wikitext] final class Titles private (
    codec: TitleCodec,
    ofThisWiki: Set[String],
    mainPage: PageTitle
):

  /** One that gives the titles with the prefixes of this wiki as they are written. */
  def this(codec: TitleCodec) = this(codec, Set.empty, PageTitle(""))

  /** The title that `text` names, in the main namespace unless it says otherwise. */
  def read(text: String): Option[Title] = read(text, Namespace.Main)

  /** The title that `text` names, in `namespace` when it has none and no `:` before it. */
  def read(text: String, namespace: Namespace): Option[Title] =
    val name = LinkTarget.decoded(text)
    // MediaWiki composes a name only when it had codes in it.
    named(if name == text then name else Normalizer.normalize(name, Normalizer.Form.NFC), namespace)

  private def named(name: String, namespace: Namespace): Option[Title] =
    if name.contains(Escapes.Unreadable) then None
    else if namespace == Namespace.Main && isSection(name) then Some(sectionOf(name))
    else
      titled(name)
        .flatMap: title =>
          if namespace == Namespace.Main || !isBare(title) || beginsWithColon(name) then Some(title)
          else
            // A prefix of this wiki alone names the main page, whatever the namespace.
            Some(withoutOwnPrefix(name))
              .filter(_.nonEmpty)
              .fold(Some(title))(rest => titled(s"${prefix(namespace)}$rest"))

  /** The title that `name` is, in which `&#97;` is no letter. */
  def readPlain(name: String): Option[Title] =
    Option.unless(name.contains(NoCharacter))(name).flatMap(named(_, Namespace.Main))

  /** The title `name` in `namespace`, whose own prefix, should it have one, is a part of the name
    * (`Title::makeTitleSafe`).
    */
  def inNamespace(namespace: Namespace, name: String): Option[Title] =
    readPlain(prefix(namespace) + name)

  /** What a title has as one space: blanks of every kind, and underscores. */
  private val Blank = "[\\p{Zs}\\x{2028}\\x{2029}_]++".r

  /** Stands for bytes that are no character. */
  private val NoCharacter = '\ufffd'

  @tailrec private def titled(name: String): Option[Title] =
    val title = LinkTarget.titleOf(name, codec)
    if !title.exists(isOfThisWiki) then title.map(withAddress).orElse(ofAddress(name))
    else
      val rest = title.fold("")(written)
      if rest.isEmpty then parsed(mainPage)
      else if rest.startsWith(":") then None
      else if rest.startsWith("#") then Some(sectionOf(rest))
      else titled(rest)

  /** Where the redirect `text` leads to, and where the text after it begins. */
  def redirect(text: String, syntax: WikiSyntax): Option[(Title, Int)] =
    for
      (written, after) <- Redirects.read(text, syntax)
      title <- onThisWiki(written)
      if title.text.value.nonEmpty
    yield (withAddress(title), after)

  /** `title`, read by the codec alone, without the prefixes of this wiki; `None` when nothing that
    * may be a title is left.
    */
  def onThisWiki(title: Title): Option[Title] =
    if isOfThisWiki(title) then titled(codec.format(title.copy(fragment = None)) + part(title))
    else Some(title)

  /** `name` without the prefixes of this wiki before it. */
  @tailrec private def withoutOwnPrefix(name: String): String =
    LinkTarget.titleOf(name, codec).filter(isOfThisWiki) match
      case None        => name
      case Some(title) => withoutOwnPrefix(written(title))

  private def isOfThisWiki(title: Title): Boolean = title.interwiki.exists(ofThisWiki)

  /** What `title` has after its prefix. */
  private def written(title: Title): String = title.text.value + part(title)

  private def part(title: Title): String = title.fragment.fold("")(name => s"#$name")

  /** The page of a user whose address begins with `::`, as no other name may. */
  private def ofAddress(name: String): Option[Title] =
    for
      at <- Option(name.indexOf("::")).filter(_ > 0)
      namespace <- codec.namespaceId(name.substring(0, at))
      address = Php.trimmed(name.substring(at + 1))
      title = withAddress(Title(namespace, TitleText(address)))
      if title.text.value != address
    yield title

  /** `title` with the address of a user written as the wiki writes it. */
  private def withAddress(title: Title): Title =
    if title.interwiki.isEmpty && (title.ns == Namespace.User || title.ns == Namespace.UserTalk)
    then title.copy(text = TitleText(IpNames.written(title.text.value)))
    else title

  /** Whether `name` has nothing before its `#`: that is a title too, of no page. */
  private def isSection(name: String): Boolean =
    withoutBlanks(withoutBlanks(name).stripPrefix(":")).startsWith("#")

  /** A place of the page itself, by what follows the `#` of `name`. */
  private def sectionOf(name: String): Title =
    val section = Blank.replaceAllIn(name.substring(name.indexOf('#') + 1), " ").stripTrailing
    Title(Namespace.Main, TitleText("")).copy(fragment = Some(section))

  private def withoutBlanks(name: String): String =
    name.dropWhile(char => char == '_' || Character.isSpaceChar(char) || char <= ' ')

  private def isBare(title: Title): Boolean =
    title.ns == Namespace.Main && title.interwiki.isEmpty

  private def beginsWithColon(name: String): Boolean =
    withoutBlanks(name).startsWith(":")

  /** The namespaces of the wiki, by their numbers. */
  def namespaces: Vector[NamespaceInfo] = codec.namespaces

  /** The other names of `namespace`. */
  def aliases(namespace: Namespace): Vector[String] = codec.aliases(namespace)

  /** The name of `namespace` as the wiki writes it, empty for the main one. */
  def nameOf(namespace: Namespace): Option[String] =
    codec.namespace(namespace).map(_.name)

  /** The namespace called `name`, by any of its names. */
  def namespace(name: String): Option[Namespace] =
    if name.isEmpty then Some(Namespace.Main) else codec.namespaceId(name)

  /** The name of `title` after its last `/`, where pages have subpages. */
  def lastPart(title: Title): String =
    val text = title.text.value
    divider(title)(_.lastIndexOf('/')).fold(text)(at => text.substring(at + 1))

  /** The name of `title` before its last `/`. */
  def withoutLastPart(title: Title): String =
    val text = title.text.value
    divider(title)(_.lastIndexOf('/')).fold(text)(text.substring(0, _))

  /** The name of `title` before its first `/`, but for those that it begins with. */
  def firstPart(title: Title): String =
    val text = title.text.value
    divider(title): name =>
      name.indexOf('/', name.indexWhere(_ != '/').max(0))
    .fold(text)(text.substring(0, _))

  /** Where `find` finds a `/` in the name of `title`, not at its start. */
  private def divider(title: Title)(find: String => Int): Option[Int] =
    Option
      .when(codec.namespace(title.ns).exists(_.subpages))(find(title.text.value))
      .filter(_ > 0)

  private def prefix(namespace: Namespace): String =
    nameOf(namespace).filterNot(_.isEmpty).fold("")(_ + ":")

  /** `title` as the wiki writes it, without its part after `#`. */
  def format(title: Title): String = codec.format(title.copy(fragment = None))

  def pageTitle(title: Title): PageTitle = PageTitle(format(title))

  /** The title that the wiki writes as `title`. */
  def parsed(title: PageTitle): Option[Title] = codec.parse(title.value).toOption.map(withAddress)

  /** What `target` names on `page` when it begins with `/` or `../`
    * (`Linker::normalizeSubpageLink`); any other is given back, and so is every one where pages
    * have no subpages.
    */
  def onPage(page: Title, target: String): String = linkOnPage(page, target).name

  /** The same, with the words that a link gets which has none of its own. */
  def linkOnPage(page: Title, target: String): LinkOnPage =
    if !codec.namespace(page.ns).exists(_.subpages) then LinkOnPage(target, None)
    else
      val hash = target.indexOf('#')
      val (name, section) = if hash < 0 then (target, "") else target.splitAt(hash)
      val path = Php.trimmed(name)
      if path.startsWith("/") then
        val below = withoutLast(path, '/').drop(1)
        val words = if path.endsWith("/") then below else path
        LinkOnPage(s"${format(page)}/${Php.trimmed(below)}$section", Some(words + section))
      else
        val (up, rest) = upwards(path)
        val above = format(page).split("/", -1).toVector.dropRight(up)
        if up == 0 || above.isEmpty then LinkOnPage(target, None)
        else
          val below = Php.trimmed(withoutLast(rest, '/'))
          val name = above.mkString("/") + (if below.isEmpty then "" else s"/$below") + section
          LinkOnPage(name, Option.when(rest.endsWith("/"))(withoutLast(rest, '/') + section))

  /** How many `../` `path` begins with, and what follows them. */
  private def upwards(path: String): (Int, String) =
    val count = Iterator.from(0).takeWhile(n => path.startsWith(Up, n * Up.length)).size
    (count, path.substring(count * Up.length))

  private val Up = "../"

  private def withoutLast(text: String, char: Char): String =
    text.substring(0, text.lastIndexWhere(_ != char) + 1)

private[wikitext] object Titles:

  /** One that reads the prefixes of the wiki itself as MediaWiki does. */
  def of(site: ExpansionSite): Titles =
    val own = site.interwiki.getOrElse(Vector.empty).filter(_.currentWiki).map(_.prefix)
    Titles(site.syntax.titles, own.toSet, site.general.mainpage)
