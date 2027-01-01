package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.tables.WikiTable

/** The question of a link to discuss as a cell of a wiki table: a text, in which only a bare
  * address of `http` or `https` stays a link.
  */
private[cli] object WikiQuestion:

  /** An address ends before every character that could close the link or mean something to the wiki
    * (`|`, braces, brackets, `<`, `>`, quotes), and before a blank or an invisible one.
    */
  private val Address = """https?://[\p{L}\p{N}\-._~:/?#@!$&()*+,;=%]+""".r

  /** What the wiki replaces wherever it stands, an address too: signatures, and the underscores
    * around a magic word.
    */
  private val Replaced = "~|_{2,}".r

  private val Codes = Map('~' -> "%7E", '_' -> "%5F")

  /** Ends an address without a mark on the page. */
  private val End = "<nowiki/>"
  private val Wrapped = "<nowiki>"

  def apply(question: String): String =
    val matcher = Address.pattern.matcher(question)
    val found =
      Iterator.continually(matcher).takeWhile(_.find()).map(m => (m.start, m.end)).toVector
    val starts = 0 +: found.map((_, end) => end)
    val ends = found.map((start, _) => start) :+ question.length
    val texts = starts.zip(ends).zipWithIndex.map { case ((from, to), at) =>
      text(question.substring(from, to), at > 0)
    }
    val addresses = found.map((from, to) => address(question.substring(from, to))) :+ ""
    texts.zip(addresses).map((text, address) => text + address).mkString

  /** A text escaped by the tables' own rules, kept apart from the address that it may follow. */
  private def text(text: String, follows: Boolean): String =
    val plain = WikiTable.plain(text)
    val apart = plain.isEmpty || plain.startsWith(" ") || plain.startsWith(Wrapped)
    if follows && !apart then End + plain else plain

  private def address(address: String): String =
    Replaced.replaceAllIn(address, found => found.matched.map(Codes).mkString)
