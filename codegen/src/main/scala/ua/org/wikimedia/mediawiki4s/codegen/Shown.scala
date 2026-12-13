package ua.org.wikimedia.mediawiki4s.codegen

/** Text from a wiki or a snapshot, made safe to put in an error or log message: control, format
  * (bidirectional overrides and isolates, zero-width marks), separator and unassigned characters
  * are written as `\uXXXX`, and the result is cut to a fixed length with a `...` marker. Every
  * message of the generator that quotes such text goes through here.
  */
private[codegen] object Shown:

  val DefaultLength: Int = 80
  val ListLength: Int = 200

  private val Marker = "..."

  private def hidden(c: Char): Boolean =
    Character.getType(c) match
      case Character.CONTROL | Character.FORMAT | Character.LINE_SEPARATOR |
          Character.PARAGRAPH_SEPARATOR | Character.UNASSIGNED | Character.PRIVATE_USE |
          Character.SURROGATE =>
        // a well-formed pair of surrogates is one character, kept as it is
        !Character.isSurrogate(c)
      case _ => c == '\u007f'

  /** `text` with the hidden characters escaped, at most `max` characters of the escaped text. */
  def apply(text: String, max: Int = DefaultLength): String =
    val out = new java.lang.StringBuilder
    var i = 0
    while i < text.length && out.length <= max do
      val c = text.charAt(i)
      if Character.isHighSurrogate(c) && i + 1 < text.length &&
        Character.isLowSurrogate(text.charAt(i + 1))
      then
        out.append(c).append(text.charAt(i + 1))
        i += 2
      else
        if Character.isSurrogate(c) || hidden(c) then
          out.append("\\u%04x".formatLocal(java.util.Locale.ROOT, c.toInt))
        else out.append(c)
        i += 1
    if out.length > max then out.substring(0, max) + Marker else out.toString

  /** The items joined by `, `, escaped and cut as one text. */
  def list(items: Iterable[String], max: Int = ListLength): String =
    apply(items.mkString(", "), max)
