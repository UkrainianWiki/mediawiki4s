package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

/** Writes names and texts of a style sheet so that nothing in them is read as anything else. */
private[styles] object CssEscapes:

  /** `Token::escapeIdent` */
  def ident(name: String): String =
    val digitAt = if name.startsWith("-") then 1 else 0
    escaped(name)((char, at) => isOutsideName(char) || (at <= digitAt && isDigit(char)))

  /** A name that may begin with a digit. */
  def name(name: String): String = escaped(name)((char, _) => isOutsideName(char))

  /** `Token::escapeString` */
  def quoted(text: String): String =
    escaped(text)((char, _) => (isHidden(char) && char != ' ') || "\"\\<>".indexOf(char) >= 0)

  /** The unit of the number `number`: one that begins as an exponent does is escaped. */
  def unit(number: String, unit: String): String =
    val written = ident(unit)
    if number.exists("eE".contains(_)) || !Exponent.matches(written) then written
    else s"${coded(written.charAt(0))}${written.substring(1)}"

  private val Exponent = "(?s)[eE][+-]?[0-9].*+".r

  private def escaped(text: String)(isEscaped: (Int, Int) => Boolean): String =
    val out = StringBuilder()
    text.codePoints.toArray.zipWithIndex.foreach: (char, at) =>
      if !isEscaped(char, at) then out ++= Character.toString(char)
      else if (isHidden(char) && char != ' ') || isHex(char) || char == '<' || char == '>' then
        out ++= coded(char)
      else out ++= "\\" ++= Character.toString(char)
    out.result()

  private def coded(char: Int): String = s"\\${Integer.toHexString(char)} "

  private def isOutsideName(char: Int): Boolean =
    if char >= FirstOther then isHidden(char)
    else !CssTokens.isNameChar(char)

  private val FirstOther = 0x80

  /** White space, and what cannot be seen: `[\p{Z}\p{Cc}\p{Cf}\p{Co}\p{Cs}]`. */
  private def isHidden(char: Int): Boolean = Character.getType(char).toByte match
    case Character.SPACE_SEPARATOR | Character.LINE_SEPARATOR | Character.PARAGRAPH_SEPARATOR |
        Character.CONTROL | Character.FORMAT | Character.PRIVATE_USE | Character.SURROGATE =>
      true
    case _ => false

  private def isDigit(char: Int): Boolean = char >= '0' && char <= '9'

  private def isHex(char: Int): Boolean = CssTokens.isHex(char)
