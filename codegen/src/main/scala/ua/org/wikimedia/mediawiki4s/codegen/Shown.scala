package ua.org.wikimedia.mediawiki4s.codegen

/** Text from a wiki or a snapshot, made safe to put in an error or log message: control, format
  * (bidirectional overrides and isolates, zero-width marks, the Tags block), separator,
  * private-use, unassigned and lone-surrogate code points are written as `\uXXXX` (a supplementary
  * one as its two UTF-16 units), a backslash as `\\`, so that an escape in a message is never the
  * wiki's own text; the result is cut at a code-point boundary to a fixed length with a `...`
  * marker. Every message of the generator that quotes such text goes through here, `ApiModel.quote`
  * included.
  */
private[codegen] object Shown:

  val DefaultLength: Int = 80
  val ListLength: Int = 200

  private val Marker = "..."

  private def hidden(cp: Int): Boolean =
    Character.getType(cp) match
      case Character.CONTROL | Character.FORMAT | Character.LINE_SEPARATOR |
          Character.PARAGRAPH_SEPARATOR | Character.UNASSIGNED | Character.PRIVATE_USE |
          Character.SURROGATE =>
        true
      case _ => false

  /** One code point as it appears in a message. */
  private def piece(cp: Int): String =
    if cp == '\\' then "\\\\"
    else if hidden(cp) then
      Character.toChars(cp).map(c => "\\u%04x".formatLocal(java.util.Locale.ROOT, c.toInt)).mkString
    else new String(Character.toChars(cp))

  /** `text` with the hidden characters escaped, at most `max` characters of the escaped text. */
  def apply(text: String, max: Int = DefaultLength): String =
    val out = new java.lang.StringBuilder
    val it = text.codePoints().iterator()
    @scala.annotation.tailrec
    def fill(): String =
      if !it.hasNext then out.toString
      else
        val p = piece(it.nextInt())
        if out.length + p.length > max then out.append(Marker).toString
        else
          val _ = out.append(p)
          fill()
    fill()

  /** The items joined by `, `, escaped and cut as one text. */
  def list(items: Iterable[String], max: Int = ListLength): String =
    apply(items.mkString(", "), max)

  /** The text in double quotes, escaped as `apply` does and `"` as `\"`; never cut. */
  def quoted(text: String): String =
    val out = new java.lang.StringBuilder("\"")
    text.codePoints().forEach { cp =>
      val _ = out.append(if cp == '"' then "\\\"" else piece(cp))
    }
    out.append('"').toString
