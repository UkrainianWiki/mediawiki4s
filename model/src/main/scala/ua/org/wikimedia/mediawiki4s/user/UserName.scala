package ua.org.wikimedia.mediawiki4s.user

import java.nio.charset.StandardCharsets.UTF_8
import java.text.Normalizer

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.title.{FirstLetter, PageTitle}

/** The name of an account, registered or temporary (MediaWiki's `User::getName()`, the `name` of a
  * `user` parameter). An underscore and a space are the same character to the wiki, so the name is
  * held with every underscore a space, the form the API answers with; nothing else is folded: the
  * first letter's case and the rest are the wiki's business, and two names that differ there are
  * different accounts here. An IP address is no user name ([[UserTarget.Ip]]).
  *
  * An opaque type over `String`: the compiler tells it from any other text, while the program holds
  * it as the string it is. It compares with a user name only.
  */
opaque type UserName = String

object UserName:

  /** `name` with every underscore a space. */
  def apply(name: String): UserName = name.replace('_', ' ')

  /** The name that a person typed or pasted as `text`, written as a wiki keeps it, so that one
    * account typed two ways is one name: its letters composed (Unicode's NFC), no direction marks,
    * one space for each run of spaces and `_`, its first letter a capital, and no `User:` before
    * it, in any case. `None` when nothing is left. A prefix in a wiki's own language stays a part
    * of the name: only that wiki's `TitleCodec.userName` knows it.
    */
  def typed(text: String): Option[UserName] = typed(text, _ => false, "")

  /** As the other, with every prefix that `isUser` knows taken off as `User:` is, on a wiki in
    * `language`.
    */
  private[mediawiki4s] def typed(
      text: String,
      isUser: String => Boolean,
      language: String
  ): Option[UserName] =
    val unmarked = DirectionMarks.replaceAllIn(text, "")
    val composed = Normalizer.normalize(unmarked, Normalizer.Form.NFC)
    val spaced = Blanks.replaceAllIn(composed, " ").trim
    val bare = spaced.indexOf(':') match
      case -1 => spaced
      case at =>
        val prefix = spaced.take(at).trim
        if prefix.equalsIgnoreCase(Canonical) || isUser(prefix) then spaced.drop(at + 1).trim
        else spaced
    Option.when(bare.nonEmpty)(FirstLetter.ofTitle(bare, language))

  private val Canonical = "User"
  private val DirectionMarks: Regex =
    "[\\x{200E}\\x{200F}\\x{202A}-\\x{202E}\\x{2066}-\\x{2069}]".r
  private val Blanks: Regex = "[\\p{Z}\\s_]+".r

  /** Whether every wiki reads `text` as an account's valid name (MediaWiki's
    * `UserNameUtils::isValid`, after `TitleParser::splitTitleString`), by what is known without the
    * wiki. What its settings decide is judged by the strictest: a text with a colon may begin with
    * a namespace or another wiki's prefix, and Wikimedia's wikis take at most 85 bytes
    * (`$wgMaxNameChars`, 255 elsewhere). So a name that is refused here may still be valid on some
    * wiki; one that is taken is valid, whatever the case of its first letter.
    */
  private[mediawiki4s] def isValidAnywhere(text: String): Boolean =
    // The wiki takes the outer blanks off first, so an address between them is an address.
    val name = OuterBlanks.replaceAllIn(text, "")
    name.nonEmpty && !UserTarget.Ip.isLike(name) && NeverInName.findFirstIn(name).isEmpty &&
    !Dots.contains(name) && name.getBytes(UTF_8).length <= MaxBytes

  private val OuterBlanks: Regex = "^[ _]+|[ _]+$".r

  private val MaxBytes = 85
  private val Dots = Set(".", "..")

  /** An address as `UserNameUtils::IPV4_ADDRESS` reads one, its end hidden or not. */
  private val Ipv4Like = """\d{1,3}(?:\.\d{1,3}){2}\.(?:xxx|\d{1,3})"""

  /** What no valid name holds: `#`, `/`, a colon, the characters and sequences that no title holds,
    * and the blanks, control and private characters that `isValid` refuses; an IPv4 range with a
    * dash.
    */
  private val NeverInName: Regex =
    ("[#/:<>\\[\\]{|}\\x{00}-\\x{1F}\\x{7F}-\\x{A0}\\x{2000}-\\x{200F}\\x{2028}-\\x{202F}" +
      "\\x{3000}\\x{E000}-\\x{F8FF}\\x{FFFD}]|%[0-9A-Fa-f]{2}|&[A-Za-z0-9\\x{80}-\\x{10FFFF}]+;|~~~|" +
      s"^$Ipv4Like-$Ipv4Like$$").r

  extension (name: UserName)
    def value: String = name

    /** The account's user page, `User:` and the name (canonical prefix). */
    def page: PageTitle = PageTitle(UserPrefix + name)

    /** The account's user talk page, `User talk:` and the name (canonical prefix). */
    def talkPage: PageTitle = PageTitle(UserTalkPrefix + name)

  private val UserPrefix = "User:"
  private val UserTalkPrefix = "User talk:"

  given Ordering[UserName] = Ordering.String

  /** [[UserTarget.wire]] of a bare name or a form, here, where a name is seen as its text. */
  private[user] def wireOf(value: UserName | UserTarget): String = value match
    case target: UserTarget => target.wire
    case name: String       => name

  /** A user name compares with a user name; without this, `==` with a plain text would compile. */
  given CanEqual[UserName, UserName] = CanEqual.derived

/** What a `user` parameter can name: MediaWiki's `UserDef` types `name` ([[UserTarget.Name]]),
  * `temp` ([[UserTarget.Temp]]), `ip` ([[UserTarget.Ip]]), `interwiki` ([[UserTarget.Interwiki]]),
  * `cidr` ([[UserTarget.Range]]) and `id` ([[UserTarget.Id]]). Each parameter takes some of them
  * (its `subtypes` in `paraminfo`). The cases are not checked when built: the wiki refuses a form
  * that is not what its case says.
  */
sealed trait UserTarget:

  /** The text a `user` parameter sends. */
  def wire: String

object UserTarget:

  /** The form `text` has as a `user` parameter, by the order of MediaWiki's `UserDef::processUser`:
    * `#` and digits an id ([[Id]]), a text with `>` an imported author ([[Interwiki]],
    * `ExternalUserNames::isExternal`), a range ([[Range.parse]]), an address ([[Ip.parse]]), else a
    * name ([[Name]], an underscore read as a space). Read as text alone: a temporary account's
    * name, which only the wiki's own patterns tell apart ([[TemporaryNames]]), reads as a [[Name]],
    * sent the same; a name the wiki would refuse is still a [[Name]], refused when sent. For text
    * that comes untyped (a command line, a form, a file); code that knows the form builds it.
    */
  def parse(text: String): UserTarget =
    idOf(text)
      .orElse(Option.when(text.contains(ExternalMark))(Interwiki(text)))
      .orElse(Range.parse(text))
      .orElse(Ip.parse(text))
      .getOrElse(Name(UserName(text)))

  private val IdMark = '#'
  private val ExternalMark = '>'

  /** `#{digits}` as an id, when the digits fit one. */
  private def idOf(text: String): Option[Id] =
    Option
      .when(text.length > 1 && text.head == IdMark && text.tail.forall(c => c >= '0' && c <= '9'))(
        text.tail
      )
      .flatMap(_.toLongOption)
      .map(number => Id(UserId(number)))

  /** Who did something (MediaWiki's `actor` table: `actor_name`, with `actor_user` for an account):
    * an account, named or temporary, or no account, an IP address or an imported author. What an
    * answer gives as a revision's, an upload's or a log entry's user.
    */
  sealed trait Actor extends UserTarget:

    /** The account's name: `Some` for [[Name]] and [[Temp]], `None` for no account. */
    def account: Option[UserName]

  object Actor:

    /** [[UserTarget.parse]] of `text` when it is an actor's form: `None` for a range or an id. */
    def parse(text: String): Option[Actor] =
      UserTarget.parse(text) match
        case actor: Actor => Some(actor)
        case _            => None

  /** A named account. */
  final case class Name(name: UserName) extends Actor:
    def wire: String = name.value
    def account: Option[UserName] = Some(name)

  /** A temporary account: registered, its name made by the wiki (`UserNameUtils::isTemp`). */
  final case class Temp(name: UserName) extends Actor:
    def wire: String = name.value
    def account: Option[UserName] = Some(name)

  /** No account: an IP address, IPv4 or IPv6, as the wiki writes it. */
  final case class Ip(address: String) extends Actor:
    def wire: String = address
    def account: Option[UserName] = None

  /** No account here: an author of imported edits, named by another wiki, `{prefix}>{name}`
    * (`ExternalUserNames::isExternal`).
    */
  final case class Interwiki(name: String) extends Actor:
    def wire: String = name
    def account: Option[UserName] = None

  /** A range of IP addresses in CIDR form (`192.0.2.0/24`): what blocks and some lists take. */
  final case class Range(cidr: String) extends UserTarget:
    def wire: String = cidr

  /** An account named by its id, sent as `#{id}`. */
  final case class Id(id: UserId) extends UserTarget:
    def wire: String = s"$IdMark${id.value}"

  /** The text a `user` parameter sends for a bare name or any form. */
  def wire(value: UserName | UserTarget): String = UserName.wireOf(value)

  object Ip:

    /** `text` when it is an IP address as MediaWiki's `IPUtils::isIPAddress` reads one: IPv4, four
      * decimal parts of one to three digits, each at most 255; IPv6, eight groups of one to four
      * hexadecimal digits, any case, a run of zero groups written once as `::` (no IPv4 tail). Read
      * as text, never through a name lookup.
      */
    def parse(text: String): Option[Ip] =
      Option.when(Address.isV4(text) || Address.isV6(text))(Ip(text))

    /** Whether `name` has the form of an IP address, so that no account has it (MediaWiki's
      * `UserNameUtils::isIP`): any that [[parse]] reads, one of version 4 with numbers over 255 or
      * its end hidden, as old wikis wrote them (`192.0.2.xxx`), and one of version 6 that ends as
      * one of version 4. One of version 6 has all its groups or a `::`, so a time of day is none.
      */
    def isLike(name: String): Boolean = Like.matches(name)

    private val Quad = """\d{1,3}(?:\.\d{1,3}){2}\.(?:\d{1,3}|xxx)"""
    private val Group = "[0-9a-fA-F]{0,4}"
    private val Like: Regex =
      (s"$Quad|$Group(?::$Group){7}|$Group(?::$Group){5}:$Quad|" +
        s"(?=.*::)$Group(?::$Group){2,8}(?::$Quad)?").r

  object Range:

    /** `text` when it is an address ([[Ip.parse]]), `/` and a decimal prefix of at most 32 bits for
      * IPv4 or 128 for IPv6.
      */
    def parse(text: String): Option[Range] =
      text.split('/') match
        case Array(address, prefix) if Address.decimal(prefix, PrefixDigits) =>
          val bits = prefix.toInt
          val max =
            if Address.isV4(address) then Some(Address.V4Bits)
            else Option.when(Address.isV6(address))(Address.V6Bits)
          max.filter(bits <= _).map(_ => Range(text))
        case _ => None

    private val PrefixDigits = 3

  private object Address:
    val V4Bits: Int = 32
    val V6Bits: Int = 128
    private val V4Parts = 4
    private val V4Digits = 3
    private val V4Max = 255
    private val V6Groups = 8
    private val V6Digits = 4
    private val Hex = 16
    private val Gap = "::"

    def decimal(text: String, digits: Int): Boolean =
      text.nonEmpty && text.length <= digits && text.forall(c => c >= '0' && c <= '9')

    def isV4(text: String): Boolean =
      val parts = text.split("\\.", -1)
      parts.length == V4Parts && parts.forall(p => decimal(p, V4Digits) && p.toInt <= V4Max)

    private def hexGroup(text: String): Boolean =
      text.nonEmpty && text.length <= V6Digits && text.forall(c => Character.digit(c, Hex) >= 0)

    private def groups(text: String): Option[Vector[String]] =
      if text.isEmpty then Some(Vector.empty)
      else
        val parts = text.split(":", -1).toVector
        Option.when(parts.forall(hexGroup))(parts)

    def isV6(text: String): Boolean =
      text.indexOf(Gap) match
        case -1 => groups(text).exists(_.length == V6Groups)
        case at =>
          val rest = text.substring(at + Gap.length)
          !rest.contains(Gap) && (
            for
              head <- groups(text.substring(0, at))
              tail <- groups(rest)
            yield head.length + tail.length < V6Groups
          ).contains(true)
