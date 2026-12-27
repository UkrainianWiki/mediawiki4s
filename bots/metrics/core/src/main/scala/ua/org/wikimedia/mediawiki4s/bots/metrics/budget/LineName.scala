package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.text.Normalizer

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
    val (mine, others) = (LineName.words(whole), LineName.words(other.whole))
    val left = mine.foldLeft(others)((left, word) =>
      left.indexWhere(LineName.isOneWord(word, _)) match
        case -1 => left
        case at => left.patch(at, Vector.empty, 1)
    )
    val same = others.size - left.size
    same + same > mine.size.max(others.size)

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

  private def isOneWord(one: String, other: String): Boolean =
    def sameLetters(a: String, b: String): Int = a.lazyZip(b).takeWhile((x, y) => x == y).size
    val shorter = one.length.min(other.length)
    val longer = one.length.max(other.length)
    val first = sameLetters(one, other)
    val last = sameLetters(one.reverse, other.reverse).min(shorter - first)
    val hasOtherEnding = first >= FewestLetters && longer - first <= LongestEnding
    one == other || !hasDigit(one + other) && (longer - first - last <= 1 || hasOtherEnding)
