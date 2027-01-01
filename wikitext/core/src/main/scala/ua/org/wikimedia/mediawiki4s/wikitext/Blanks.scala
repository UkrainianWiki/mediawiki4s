package ua.org.wikimedia.mediawiki4s.wikitext

/** The blanks that PHP's `trim` cuts, and so MediaWiki from a name and a named value: not the
  * no-break space.
  */
private[wikitext] object Blanks:

  def isBlank(char: Char): Boolean = " \t\n\r\u0000\u000b".indexOf(char) >= 0

  /** `text` without the blanks around it. */
  def trimmed(text: String): String =
    val from = text.indexWhere(!isBlank(_))
    if from < 0 then "" else text.substring(from, text.lastIndexWhere(!isBlank(_)) + 1)

  /** The same for letters that are read as they are asked for. */
  def trimmed(letters: Iterator[Char]): Iterator[Char] =
    val left = letters.dropWhile(isBlank).buffered
    Iterator
      .continually:
        val blanks = StringBuilder()
        while left.headOption.exists(isBlank) do blanks += left.next()
        if left.hasNext then blanks.result() + left.next() else ""
      .takeWhile(_.nonEmpty)
      .flatten

  def leading(text: String): String = text.takeWhile(isBlank)

  def trailing(text: String): String = before(text, text.length)

  /** The blanks of `text` that end at `end`. */
  def before(text: String, end: Int): String =
    text.substring(text.lastIndexWhere(!isBlank(_), end - 1) + 1, end)

  /** The blanks at the start of `text`, those of its first line only. */
  def beforeLineEnd(text: String): String =
    text.takeWhile(char => isBlank(char) && char != '\n' && char != '\r')
