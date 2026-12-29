package ua.org.wikimedia.mediawiki4s.title

import java.nio.charset.StandardCharsets
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.user.UserName

/** Parses and formats titles for one wiki. A pure value built from [[SiteInfo]] or from its
  * namespaces, aliases and interwiki prefixes. The server stays the authority on normalisation:
  * relative paths, percent sequences and tilde runs are left to it. The length limit is applied
  * here: 255 bytes, 512 for a `Special:` title. A title of a namespace the site does not list is
  * formatted without a prefix.
  */
final class TitleCodec private (
    byId: Map[Namespace, NamespaceInfo],
    aliasesById: Map[Namespace, Vector[String]],
    byName: Map[String, Namespace],
    interwikis: Set[String],
    defaultCase: NamespaceInfo.Case,
    language: String
):
  import TitleCodec.*

  def parse(text: String): Either[TitleError, Title] =
    val cleaned = trimSpaces(collapse(text))
    val noColon = if cleaned.startsWith(":") then trimSpaces(cleaned.drop(1)) else cleaned
    val (beforeHash, fragment) = noColon.indexOf('#') match
      case -1 => (noColon, None)
      case i  =>
        (trimSpaces(noColon.substring(0, i)), Some(noColon.substring(i + 1)).filter(_.nonEmpty))
    val (ns, interwiki, rest) = splitPrefix(beforeHash)
    if rest.isEmpty && interwiki.isEmpty then Left(TitleError.Empty)
    else
      val illegal =
        if interwiki.isEmpty && rest.startsWith(":") then Some(':') else rest.find(isIllegal)
      illegal match
        case Some(c) => Left(TitleError.IllegalCharacter(c))
        case None    =>
          val rule = byId.get(ns).fold(defaultCase)(_.caseRule)
          val cased =
            if interwiki.isEmpty && rule == NamespaceInfo.Case.FirstLetter then
              FirstLetter.ofTitle(rest, language)
            else rest
          val bytes = cased.getBytes(StandardCharsets.UTF_8).length
          val max = if ns == Namespace.Special then MaxSpecialBytes else MaxBytes
          if bytes > max then Left(TitleError.TooLong(bytes))
          else Right(Title(ns, TitleText(cased), fragment, interwiki))

  /** `{interwiki:}{Namespace:}{text}`, without the fragment. */
  def format(title: Title): String =
    val prefix = title.interwiki.fold("")(_ + ":")
    val name =
      if title.ns == Namespace.Main then ""
      else byId.get(title.ns).map(_.name + ":").getOrElse("")
    prefix + name + title.text.value

  /** This codec for a wiki in `language` (its content language, `tr`), which may have rules of its
    * own for the first letter. The codec of a [[SiteInfo]] knows its language.
    */
  def forLanguage(language: String): TitleCodec =
    new TitleCodec(byId, aliasesById, byName, interwikis, defaultCase, language)

  /** [[parse]] under the name the other title types use. */
  def read(text: String): Either[TitleError, Title] = parse(text)

  /** The title of `text` in `ns` as the wiki writes it: the namespace's local name and `:`, no
    * prefix for the main namespace. `None` for another namespace this codec does not list (one an
    * extension removed while its pages stay, a codec built from a partial list), whose title it
    * cannot write: [[format]] would write it without a prefix, as a page of the main namespace.
    */
  def title(ns: Namespace, text: TitleText): Option[PageTitle] =
    Option.when(ns == Namespace.Main || byId.contains(ns))(PageTitle(format(Title(ns, text))))

  /** `title` as a file's when its prefix is a name of the file namespace this codec knows (local,
    * canonical or an alias); `None` otherwise or when it is no title. The name is the one the wiki
    * would write: its namespace's case rule applied (`File:a.jpg` is `File("A.jpg")` on a
    * `first-letter` wiki) and a fragment left out, where [[PageTitle.asFile]] keeps the text as
    * given.
    */
  def asFile(title: PageTitle): Option[FileTitle] =
    in(title, Namespace.File).map(text => File(text.value))

  /** `title` as a category's, as [[asFile]] does for the category namespace (the case rule applied,
    * a fragment left out).
    */
  def asCategory(title: PageTitle): Option[CategoryTitle] =
    in(title, Namespace.Category).map(text => Category(text.value))

  private def in(title: PageTitle, namespace: Namespace): Option[TitleText] =
    parse(title.value).toOption.filter(t => t.ns == namespace && t.interwiki.isEmpty).map(_.text)

  def normalize(text: String): Either[TitleError, String] = parse(text).map(format)

  /** The namespaces that the site lists, by their numbers. */
  def namespaces: Vector[NamespaceInfo] = byId.values.toVector.sortBy(_.id)

  /** The other names of the namespace `id`, in the site's order. */
  def aliases(id: Namespace): Vector[String] = aliasesById.getOrElse(id, Vector.empty)

  /** Both parse, to titles equal but for the fragment. */
  def same(a: String, b: String): Boolean =
    (parse(a), parse(b)) match
      case (Right(x), Right(y)) => x.copy(fragment = None) == y.copy(fragment = None)
      case _                    => false

  def namespace(id: Namespace): Option[NamespaceInfo] = byId.get(id)

  /** A local, canonical or alias name; case and `_` are ignored. */
  def namespaceId(name: String): Option[Namespace] = byName.get(key(name))

  /** The account's name that a person typed as `text`, as `UserName.typed` writes it, without this
    * wiki's own name of the user namespace too (`Benutzer:`, `Користувачка:`): local, canonical or
    * an alias, which the forms for a user's gender are. `None` when nothing is left.
    */
  def userName(text: String): Option[UserName] =
    UserName.typed(text, namespaceId(_).contains(Namespace.User), language)

  private def splitPrefix(text: String): (Namespace, Option[String], String) =
    text.indexOf(':') match
      case -1 => (Namespace.Main, None, text)
      case i  =>
        val prefix = key(text.substring(0, i))
        val remainder = trimSpaces(text.substring(i + 1))
        byName.get(prefix) match
          case Some(id)                   => (id, None, remainder)
          case None if interwikis(prefix) => (Namespace.Main, Some(prefix), remainder)
          case None                       => (Namespace.Main, None, text)

object TitleCodec:
  val MaxBytes: Int = 255

  /** The allowance of a `Special:` title. */
  val MaxSpecialBytes: Int = 512

  /** The site's namespaces, aliases and interwiki prefixes; a namespace the site does not list
    * takes the site's general case rule.
    */
  def apply(site: SiteInfo): TitleCodec =
    build(site.namespaces, site.namespaceAliases, site.interwikiMap, site.general.caseRule)
      .forLanguage(site.general.lang)

  /** From the parts of a site, without its general facts: a namespace the parts do not list takes
    * the `first-letter` case rule, and the first letter no rule of a language ([[forLanguage]]).
    */
  def apply(
      namespaces: Vector[NamespaceInfo],
      aliases: Vector[SiteInfo.NamespaceAlias] = Vector.empty,
      interwiki: Vector[SiteInfo.Interwiki] = Vector.empty
  ): TitleCodec =
    build(namespaces, aliases, interwiki, NamespaceInfo.Case.FirstLetter)

  private def build(
      namespaces: Vector[NamespaceInfo],
      aliases: Vector[SiteInfo.NamespaceAlias],
      interwiki: Vector[SiteInfo.Interwiki],
      defaultCase: NamespaceInfo.Case
  ): TitleCodec =
    val named = namespaces.filter(_.id != Namespace.Main).sortBy(_.id)
    val canonical = named.flatMap(n => n.canonical.map(key(_) -> n.id))
    val aliasNames = aliases.filter(_.id != Namespace.Main).map(a => key(a.alias) -> a.id)
    val local = named.map(n => key(n.name) -> n.id)
    // MediaWiki's precedence: canonical names, then aliases, then local names; the first wins.
    // An empty name names nothing.
    val names = (canonical ++ aliasNames ++ local).reverse.toMap - ""
    new TitleCodec(
      namespaces.map(n => n.id -> n).toMap,
      aliases.groupMap(_.id)(_.alias),
      names,
      interwiki.map(w => key(w.prefix)).toSet,
      defaultCase,
      NoLanguage
    )

  private val NoLanguage = ""

  /** The comparison form of a namespace name or an interwiki prefix. This is the one case-folding
    * helper, and it uses `Locale.ROOT`, so the default locale never matters.
    */
  private def key(name: String): String =
    trimSpaces(collapse(name)).toLowerCase(Locale.ROOT)

  private def isSpace(c: Char): Boolean =
    c == '_' || c == '\u00a0' || c == '\u1680' || c == '\u180e' ||
      (c >= '\u2000' && c <= '\u200a') || c == '\u2028' || c == '\u2029' || c == '\u202f' ||
      c == '\u205f' || c == '\u3000'

  /** Rule 1 without the trim: the space-like characters become spaces, runs collapse. */
  private def collapse(text: String): String =
    val sb = StringBuilder()
    text.foreach { c =>
      val ch = if isSpace(c) then ' ' else c
      if !(ch == ' ' && sb.nonEmpty && sb.last == ' ') then sb.append(ch)
    }
    sb.toString

  private def trimSpaces(text: String): String =
    val from = text.indexWhere(_ != ' ')
    if from < 0 then "" else text.substring(from, text.lastIndexWhere(_ != ' ') + 1)

  private def isIllegal(c: Char): Boolean =
    "<>[]|{}".indexOf(c) >= 0 || c <= '\u001f' || c == '\u007f'
