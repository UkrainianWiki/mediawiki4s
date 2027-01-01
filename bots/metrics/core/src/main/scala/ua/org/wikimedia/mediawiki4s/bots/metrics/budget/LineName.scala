package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.text.Normalizer

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.KeptCell

/** A line's name as it is compared: in any case, with any spaces and dashes. `bare` is without a
  * remark in brackets at its end.
  */
private[budget] final case class LineName(whole: String, bare: String):

  /** Whether the two are one name, of which one may have a remark that the other lacks. */
  def isOneWith(other: LineName): Boolean =
    whole == other.whole || bare == other.bare && !(hasRemark && other.hasRemark)

  /** Whether more than half of the words of the longer name are in the other too. Words of fewer
    * than four letters do not count, unless they have a digit. A word is another's when one letter
    * was added, lost or changed, or when only their endings differ: the same first letters, four at
    * least, with at most three after them. A word with a digit has to be the same.
    */
  def isLike(other: LineName): Boolean =
    val (mine, others) = (words, other.words)
    val left = mine.foldLeft(others)((left, word) =>
      left.indexWhere(LineName.isOneWord(word, _)) match
        case -1 => left
        case at => left.patch(at, Vector.empty, 1)
    )
    val same = others.size - left.size
    same + same > mine.size.max(others.size)

  /** Those by which it is compared with one that [[isLike]] it. */
  def words: Vector[String] = LineName.words(whole)

  private def hasRemark: Boolean = whole != bare

private[budget] object LineName:

  private val Dash = """\s*[\p{Pd}\u2212]\s*""".r
  private val Remark = """\s*\([^()]*\)$""".r
  private val Word = """[\p{L}\p{M}\p{Nd}]+""".r

  private val FewestLetters = 4
  private val LongestEnding = 3

  def of(text: String): LineName =
    val key = KeptCell.key(Normalizer.normalize(text, Normalizer.Form.NFC))
    val whole = Dash.replaceAllIn(key, "-")
    val bare = Remark.replaceFirstIn(whole, "")
    LineName(whole, if bare.isEmpty then whole else bare)

  private def words(name: String): Vector[String] =
    Word.findAllIn(name).toVector.filter(word => word.length >= FewestLetters || hasDigit(word))

  private def hasDigit(word: String): Boolean = word.exists(_.isDigit)

  /** Whether two words are one, as [[LineName.isLike]] says. */
  def isOneWord(one: String, other: String): Boolean =
    one == other || (one.length - other.length).abs <= LongestEnding &&
      isOtherForm(one, other) && !hasDigit(one) && !hasDigit(other)

  /** Whether two words differ by one letter, or by their endings alone. */
  private def isOtherForm(one: String, other: String): Boolean =
    val shorter = one.length.min(other.length)
    val longer = one.length.max(other.length)
    @tailrec def first(same: Int): Int =
      if same < shorter && one.charAt(same) == other.charAt(same) then first(same + 1) else same
    @tailrec def last(same: Int, most: Int): Int =
      val isSame = same < most &&
        one.charAt(one.length - 1 - same) == other.charAt(other.length - 1 - same)
      if isSame then last(same + 1, most) else same
    val begin = first(0)
    longer - begin - last(0, shorter - begin) <= 1 ||
    begin >= FewestLetters && longer - begin <= LongestEnding
