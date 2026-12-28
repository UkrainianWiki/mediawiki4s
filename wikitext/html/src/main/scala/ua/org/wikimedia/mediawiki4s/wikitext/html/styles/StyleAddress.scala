package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.html.StyleRules

/** Tells which addresses a style sheet may ask for. */
private[styles] object StyleAddress:

  /** `TemplateStylesMatcherFactory::checkUrl`, but for signs like a tab: a browser takes them out,
    * so that `.`, a tab and `.` lead out of a folder.
    */
  def isAllowed(rules: StyleRules)(kind: String, address: String): Boolean =
    val plain = decoded(address)
    val path = withoutQuery(plain)
    !address.exists(_ < ' ') && !path.contains('\\') && Dots.findFirstIn(path).isEmpty &&
    rules.addresses.getOrElse(kind, Vector.empty).exists(_.findFirstIn(plain).isDefined)

  private val Code = "%([2-7][0-9A-Fa-f])".r
  private val HexRadix = 16
  private val Special = "\"#%<>[\\]^`{|}/?&=+;"

  /** `address` with the characters that need no code. */
  private def decoded(address: String): String = Code.replaceAllIn(
    address,
    code =>
      val char = Integer.parseInt(code.group(1), HexRadix).toChar
      Regex.quoteReplacement(if Special.contains(char) then code.matched else char.toString)
  )

  /** `address` to its first `#` or `?`, but one that a line end follows is no end of it. */
  private def withoutQuery(address: String): String =
    val end = if address.endsWith("\n") then address.length - 1 else address.length
    val line = address.lastIndexOf('\n', end - 1) + 1
    val query = address.indexWhere("#?".contains(_), line)
    if query < 0 || query >= end then address else address.substring(0, query)

  /** A part of a path that is only dots. */
  private val Dots = "(?d)(?:^|/|%2[fF])\\.++(?:/|%2[fF]|$)".r
