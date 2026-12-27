package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.Locale

/** The addresses that the pages of users without an account are called by, each written in one way
  * (`IPUtils::sanitizeIP`): `2001:db8::1` is `2001:DB8:0:0:0:0:0:1`.
  */
private[expand] object IpNames:

  def written(name: String): String = if name.length > Longest then name else ofAddress(name)

  /** No address is longer, with its zeros and its range written out. */
  private val Longest = 64

  private def ofAddress(name: String): String = name match
    case Four(address, range) => LeadingZeros.replaceAllIn(address, "") + orNone(range)
    case Six(address, range) if name != ":" =>
      words(address).fold(name)(_.map(short).mkString(":") + orNone(range))
    case _ => name

  private def orNone(range: String | Null): String = Option(range).fold("")(_.toString)

  private val Byte = "(?:25[0-5]|2[0-4][0-9]|1[0-9][0-9]|0?[0-9]?[0-9])"
  private val Four = s"($Byte(?:\\.$Byte){3})(/(?:3[0-2]|[12][0-9]|[0-9]))?".r
  private val LeadingZeros = "(?:^|(?<=\\.))0+(?=[1-9]|0\\.|0$)".r

  private val Six = "([0-9A-Fa-f:]*:[0-9A-Fa-f:]*)(/(?:12[0-8]|1[01][0-9]|[1-9][0-9]|[0-9]))?".r
  private val Word = "[0-9A-F]{1,4}"

  /** How many words an address of the sixth version has. */
  private val Words = 8

  /** The words of `address`, `None` when it is none; `::` stands for as many zeros as it lacks. */
  private def words(address: String): Option[Vector[String]] =
    val upper = address.toUpperCase(Locale.ROOT)
    val found = upper.split("::", -1).toVector.map(of) match
      case Vector(all)                                               => all
      case Vector(before, after) if before.size + after.size < Words =>
        before ++ Vector.fill(Words - before.size - after.size)("0") ++ after
      case _ => Vector.empty
    Option.when(found.size == Words && found.forall(_.matches(Word)))(found)

  private def of(part: String): Vector[String] =
    if part.isEmpty then Vector.empty else part.split(":", -1).toVector

  private def short(word: String): String = word.replaceFirst("^0+(?=.)", "")
