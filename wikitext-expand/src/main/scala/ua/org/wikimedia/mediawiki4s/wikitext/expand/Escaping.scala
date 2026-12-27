package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** Texts with the characters that mean something written as codes. */
private[expand] object Escaping:

  /** Many texts put in place of others in one pass, the longest first, as PHP's `strtr` does. */
  final class Replacements(pairs: (String, String)*):
    private val byFirst: Map[Char, Vector[(String, String)]] =
      pairs.toVector
        .groupBy((from, _) => from.charAt(0))
        .view
        .mapValues(_.sortBy((from, _) => -from.length))
        .toMap

    def in(text: String): String =
      if !text.exists(byFirst.contains) then text
      else
        val out = StringBuilder()
        var at = 0
        while at < text.length do
          val found =
            byFirst.get(text.charAt(at)).flatMap(_.find((from, _) => text.startsWith(from, at)))
          found match
            case Some((from, to)) =>
              out ++= to
              at += from.length
            case None =>
              out += text.charAt(at)
              at += 1
        out.toString

  private val Html =
    Replacements("&" -> "&amp;", "<" -> "&lt;", ">" -> "&gt;", "\"" -> "&quot;")
  private val HtmlWithApostrophe =
    Replacements("&" -> "&amp;", "<" -> "&lt;", ">" -> "&gt;", "\"" -> "&quot;", "'" -> "&#039;")

  /** `htmlspecialchars(…, ENT_COMPAT)`. */
  def html(text: String): String = Html.in(text)

  /** `htmlspecialchars(…)`. */
  def htmlWithApostrophe(text: String): String = HtmlWithApostrophe.in(text)

  private val Everywhere = Replacements(
    (Vector(
      "\"" -> "&#34;",
      "&" -> "&#38;",
      "'" -> "&#39;",
      "<" -> "&#60;",
      "=" -> "&#61;",
      ">" -> "&#62;",
      "[" -> "&#91;",
      "]" -> "&#93;",
      "{" -> "&#123;",
      "|" -> "&#124;",
      "}" -> "&#125;",
      ";" -> "&#59;",
      "!!" -> "&#33;!",
      "\r\n" -> "&#13;\n",
      "__" -> "_&#95;",
      "://" -> "&#58;//",
      "\uff3f" -> "&#xFF3F;",
      "~~~" -> "~~&#126;"
    ) ++ Vector("\n", "\r").flatMap: line =>
      Vector(
        "!" -> "&#33;",
        "#" -> "&#35;",
        "*" -> "&#42;",
        ":" -> "&#58;",
        " " -> "&#32;",
        "\r" -> "&#13;",
        "\t" -> "&#9;",
        "----" -> "&#45;---"
      ).map((after, code) => s"$line$after" -> s"$line$code"))
      :+ ("\n\n" -> "\n&#10;")*
  )

  private val AtStart =
    Replacements("+" -> "&#43;", "-" -> "&#45;", "_" -> "&#95;", "~" -> "&#126;")
  private val AtEnd = Replacements(
    "_" -> "&#95;",
    "~" -> "&#126;",
    "\n" -> "&#10;",
    "\r" -> "&#13;",
    "\t" -> "&#9;"
  )

  /** `text` so that a page shows it as it is, whatever stands around it (`wfEscapeWikiText`).
    * MediaWiki does more on a wiki that makes links of `ISBN 1` and its like, which none does
    * unless it is told to.
    *
    * @param protocols
    *   the wiki's, as `mailto:` and `https://`
    */
  def wikitext(text: String, protocols: Vector[String]): String =
    if text.isEmpty then ""
    else
      val inside = Everywhere.in(s"\n$text").substring(1)
      val first = AtStart.in(inside.take(1))
      val whole =
        if inside.length == 1 then AtEnd.in(first)
        else first + inside.substring(1, inside.length - 1) + AtEnd.in(inside.takeRight(1))
      protocols
        .filter(_.endsWith(":"))
        .foldLeft(whole)((escaped, protocol) => withoutProtocol(escaped, protocol.dropRight(1)))

  private def withoutProtocol(text: String, name: String): String =
    val at = text.indexOf(':')
    if at < 0 then text
    else
      s"(?i)\\b(${java.util.regex.Pattern.quote(name)}):".r
        .replaceAllIn(
          text,
          found => java.util.regex.Matcher.quoteReplacement(s"${found.group(1)}&#58;")
        )

  /** How many bytes `text` has in UTF-8. */
  def bytes(text: String): Long =
    var count = 0L
    var at = 0
    while at < text.length do
      val char = text.charAt(at)
      count += (
        if char < '\u0080' then 1
        else if char < '\u0800' || Character.isSurrogate(char) then 2
        else 3
      )
      at += 1
    count
