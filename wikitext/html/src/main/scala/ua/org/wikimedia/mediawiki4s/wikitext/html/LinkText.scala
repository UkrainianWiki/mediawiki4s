package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.wikitext.Escapes

/** What stands after a `[[`: the target of a link and its words, which are empty when it has none.
  * `trail` is what follows its `]]`; without one the link is not closed.
  */
final private[html] case class LinkText(target: String, words: String, trail: Option[String])

private[html] object LinkText:

  /** `piece` as a link, `None` when no link begins so. */
  def read(piece: String): Option[LinkText] =
    val end = piece.indexWhere(isNever) match
      case -1 => piece.length
      case at => at
    if end == 0 then None
    else if piece.startsWith("]]", end) then
      Some(LinkText(decoded(piece.substring(0, end)), "", Some(piece.substring(end + "]]".length))))
    else if !piece.startsWith("|", end) then None
    else Some(withWords(decoded(piece.substring(0, end)), piece.substring(end + 1)))

  /** The words have at least one character, so in `[[a|]]` they are not closed there. */
  private def withWords(target: String, rest: String): LinkText =
    val close = rest.indexOf("]]", 1)
    if close < 0 then LinkText(target, rest, None)
    else
      val words = rest.substring(0, close)
      val trail = rest.substring(close + "]]".length)
      // `[[a|[b]]]`: the first `]` is that of the words.
      if trail.startsWith("]") && words.contains('[') then
        LinkText(target, s"$words]", Some(trail.substring(1)))
      else LinkText(target, words, Some(trail))

  private def decoded(target: String): String =
    if !target.contains('%') then target
    else Escapes.percentDecoded(target).replace("<", "&lt;").replace(">", "&gt;")

  /** Whether no title may have `char`. */
  private def isNever(char: Char): Boolean =
    char < ' ' || char == '\u007f' || "<>[]{}|".indexOf(char) >= 0
