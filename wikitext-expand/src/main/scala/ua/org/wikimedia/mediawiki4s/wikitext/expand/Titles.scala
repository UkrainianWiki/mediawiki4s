package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleCodec, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.{Escapes, LinkTarget}

/** Reads the titles that a text of a page names (`Title::newFromText`). */
private[expand] final class Titles(codec: TitleCodec):

  /** The title that `text` names, in the main namespace unless it says otherwise. */
  def read(text: String): Option[Title] = read(text, Namespace.Main)

  /** The title that `text` names, in `namespace` when it has none and no `:` before it. */
  def read(text: String, namespace: Namespace): Option[Title] =
    val name = LinkTarget.decoded(text)
    if name.contains(Escapes.Unreadable) then None
    else if namespace == Namespace.Main && isSection(name) then
      Some(Title(Namespace.Main, TitleText("")))
    else
      LinkTarget
        .titleOf(name, codec)
        .flatMap: title =>
          if namespace == Namespace.Main || !isBare(title) || beginsWithColon(name) then Some(title)
          else LinkTarget.titleOf(s"${prefix(namespace)}$name", codec)

  /** Whether `name` has nothing before its `#`: that is a title too, of no page. */
  private def isSection(name: String): Boolean =
    withoutBlanks(withoutBlanks(name).stripPrefix(":")).startsWith("#")

  private def withoutBlanks(name: String): String =
    name.dropWhile(char => char == '_' || Character.isSpaceChar(char) || char <= ' ')

  private def isBare(title: Title): Boolean =
    title.ns == Namespace.Main && title.interwiki.isEmpty

  private def beginsWithColon(name: String): Boolean =
    withoutBlanks(name).startsWith(":")

  /** The name of `namespace` as the wiki writes it, empty for the main one. */
  def nameOf(namespace: Namespace): Option[String] =
    codec.namespace(namespace).map(_.name)

  private def prefix(namespace: Namespace): String =
    nameOf(namespace).filterNot(_.isEmpty).fold("")(_ + ":")

  /** `title` as the wiki writes it, without its part after `#`. */
  def format(title: Title): String = codec.format(title.copy(fragment = None))

  def pageTitle(title: Title): PageTitle = PageTitle(format(title))

  /** The title that the wiki writes as `title`. */
  def parsed(title: PageTitle): Option[Title] = codec.parse(title.value).toOption

  /** What `target` names on `page` when it begins with `/` or `../`
    * (`Linker::normalizeSubpageLink`); any other is given back, and so is every one where pages
    * have no subpages.
    */
  def onPage(page: Title, target: String): String =
    if !codec.namespace(page.ns).exists(_.subpages) then target
    else
      val hash = target.indexOf('#')
      val (name, section) = if hash < 0 then (target, "") else target.splitAt(hash)
      val path = Php.trimmed(name)
      if path.startsWith("/") then
        s"${format(page)}/${Php.trimmed(withoutLast(path, '/').drop(1))}$section"
      else
        val (up, rest) = upwards(path)
        val above = format(page).split("/", -1).toVector.dropRight(up)
        if up == 0 || above.isEmpty then target
        else
          val below = Php.trimmed(withoutLast(rest, '/'))
          above.mkString("/") + (if below.isEmpty then "" else s"/$below") + section

  /** How many `../` `path` begins with, and what follows them. */
  private def upwards(path: String): (Int, String) =
    val count = Iterator.from(0).takeWhile(n => path.startsWith(Up, n * Up.length)).size
    (count, path.substring(count * Up.length))

  private val Up = "../"

  private def withoutLast(text: String, char: Char): String =
    text.substring(0, text.lastIndexWhere(_ != char) + 1)
