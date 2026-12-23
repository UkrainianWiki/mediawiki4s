package ua.org.wikimedia.mediawiki4s.title

/** A parsed page title. `text` has spaces, no namespace prefix and no fragment. */
final case class Title(
    ns: Namespace,
    text: String,
    fragment: Option[String] = None,
    interwiki: Option[String] = None
)

object Title:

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
    Title(ns, text.replace('_', ' '))

/** Why a string is no title. */
enum TitleError:
  case Empty
  case IllegalCharacter(char: Char)
  case TooLong(bytes: Int)
