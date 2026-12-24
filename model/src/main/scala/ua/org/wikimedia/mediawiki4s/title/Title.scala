package ua.org.wikimedia.mediawiki4s.title

import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** A parsed page title. `text` has spaces, no namespace prefix and no fragment. */
final case class Title(
    ns: Namespace,
    text: TitleText,
    fragment: Option[String] = None,
    interwiki: Option[String] = None
):

  /** The user a user page or a user talk page (or a subpage of one) is about: the text before its
    * first `/`, an address ([[UserTarget.Ip.parse]]) or else a name; `None` in any other namespace.
    */
  def user: Option[UserTarget] =
    Option.when(interwiki.isEmpty && (ns == Namespace.User || ns == Namespace.UserTalk)) {
      val owner = text.value.takeWhile(_ != '/')
      UserTarget.Ip.parse(owner).getOrElse(UserTarget.Name(UserName(owner)))
    }

  /** The talk page of a subject page, in the namespace after its own (MediaWiki's
    * `NamespaceInfo::getTalk`); `None` for a talk page, a page of `Special:` or `Media:` and a
    * title of another wiki. Without the fragment.
    */
  def talk: Option[Title] =
    Option.when(interwiki.isEmpty && ns.value >= 0 && !Title.isTalk(ns))(
      Title(Namespace(ns.value + 1), text)
    )

  /** The subject page of a talk page, in the namespace before its own (MediaWiki's
    * `NamespaceInfo::getSubject`); a subject page itself otherwise. Without the fragment.
    */
  def subject: Title =
    val number = if ns.value > 0 && Title.isTalk(ns) then ns.value - 1 else ns.value
    Title(Namespace(number), text, None, interwiki)

object Title:

  /** Whether `ns` is a talk namespace: MediaWiki numbers a subject namespace even and its talk
    * namespace the odd number after it.
    */
  private def isTalk(ns: Namespace): Boolean = (ns.value & 1) == 1

  /** For an API or XML title: when `ns` is not the main namespace the text after the first ':';
    * underscores become spaces. A title of the main namespace is kept whole, colons included, and
    * so is one of another namespace that has no ':'; no namespace table is needed.
    */
  def fromPrefixed(ns: Namespace, prefixed: String): Title =
    val text =
      if ns == Namespace.Main then prefixed
      else
        prefixed.indexOf(':') match
          case -1 => prefixed
          case i  => prefixed.substring(i + 1)
    Title(ns, TitleText(text))

/** Why a string is no title. */
enum TitleError:
  case Empty
  case IllegalCharacter(char: Char)
  case TooLong(bytes: Int)
