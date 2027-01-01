package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.util.Random

/** Texts made at random of what one step of the parser looks at, by the name of the step. */
object RandomMarkup:

  private val Texts = Vector("a", "b c", " ", "\n", "\n", "\t", "ї", "&nbsp;", "1")

  private val Pieces: Map[String, Vector[String]] = Map(
    "tables" -> (Vector(
      "\n{|",
      "\n{| ",
      "\n|}",
      "\n|-",
      "\n|---",
      "\n|",
      "\n| ",
      "\n!",
      "\n|+",
      "||"
    )
      ++ Vector("!!", "|", "!", "\n:{|", "\n:: {|", "\n|-", "\n|", "[[a|b]]", "-{", " style=\"a\" ")
      ++ Vector(
        "class=b",
        "<b title=\"!!\">",
        "<",
        ">",
        "|||",
        "colspan=2|",
        "}",
        "\n |",
        "\n  {|"
      )),
    "rules" -> Vector("----", "\n-----", "\n----", "-", "\n--", "--"),
    "switches" -> (Vector("__TOC__", "__toc__", "__ЗМІСТ__", "__зміст__", "__NOTOC__", "__notoc__")
      ++ Vector(
        "__HIDDENCAT__",
        "__hiddencat__",
        "__NOINDEX__",
        "_",
        "__",
        "TOC",
        "__NOEDITSECTION__"
      )
      ++ Vector("__БЕЗ_ЗМІСТУ__", "__ІНДЕКС__", "__FORCETOC__")),
    "quotes" -> Vector(
      "'",
      "''",
      "''",
      "'''",
      "'''",
      "''''",
      "'''''",
      "''''''",
      " ",
      "0",
      " a",
      " ab"
    ),
    "headings" -> Vector(
      "=",
      "==",
      "===",
      "\n=",
      "\n==",
      "\n===",
      "======",
      "\n=======",
      "== ",
      " =="
    ),
    "blocks" -> (Vector(
      "\n*",
      "\n#",
      "\n:",
      "\n;",
      "*",
      "#",
      ":",
      ";",
      ": ",
      "\n ",
      "\n ",
      "\n\n",
      "\n"
    )
      ++ Vector("<b>", "</b>", "<br />", "<br>", "<pre>", "</pre>", "<div>", "</div>", "<table>")
      ++ Vector(
        "</table>",
        "<td>",
        "</td>",
        "<tr>",
        "<blockquote>",
        "</blockquote>",
        "<h2>",
        "</h2>"
      )
      ++ Vector(
        "<p>",
        "</p>",
        "<ul>",
        "<li>",
        "</li>",
        "<hr />",
        "<style a>",
        "</style>",
        "-{",
        "}-"
      )
      ++ Vector(
        "<link rel=\"a\">",
        "<a href=\"b:c\">",
        "</a>",
        "<!--",
        "-->",
        "<center>",
        "<figure>"
      )
      ++ Vector("<meta property=\"mw:a\">", "<TD>", "<table", "<tdx>", "<", ">", "/>"))
  )

  val Names: Vector[String] = Pieces.keys.toVector.sorted

  /** `count` texts for each step in turn, with its name. */
  def texts(seed: Long, count: Int): Vector[(String, String)] =
    val random = Random(seed)
    Vector.tabulate(count): n =>
      val name = Names(n % Names.size)
      val length = 1 + random.nextInt(if random.nextInt(4) == 0 then 40 else 12)
      name -> Vector
        .fill(length)(one(random, if random.nextInt(3) == 0 then Texts else Pieces(name)))
        .mkString

  private val OfLists =
    (Vector(
      "\n*",
      "\n#",
      "\n:",
      "\n;",
      "\n* a",
      "\n** b",
      "\n*: c",
      "\n; d : e",
      "\n;; f",
      "*",
      "#"
    )
      ++ Vector(":", ";", " : ", ": ", "\n", "\n\n", "\n ", "<b>", "</b>", "''", ", ''")
      ++ Vector(
        "<br />",
        "<span title=\"a:b\">",
        "</span>",
        "<span/>",
        "<div>",
        "</div>",
        "-{",
        "}-"
      )
      ++ Vector(
        "<pre>",
        "<!--c-->",
        "\n<!--c-->",
        "<",
        ">",
        "\n{|",
        "\n|",
        "\n|}",
        "\n=="
      ))

  /** `count` texts of lists. */
  def lists(seed: Long, count: Int): Vector[String] =
    val random = Random(seed)
    Vector.fill(count):
      val length = 1 + random.nextInt(if random.nextInt(4) == 0 then 40 else 12)
      Vector.fill(length)(one(random, if random.nextInt(4) == 0 then Texts else OfLists)).mkString

  private val OfHtmlLists =
    Vector("<ul>", "<ul>", "<ol>", "<dl>", "</ul>", "</ul>", "</ol>", "</dl>", "<li>", "<li>") ++
      Vector("<li>", "</li>", "</li>", "<dt>", "</dt>", "<dd>", "</dd>", "<li/>", "<ul/>", "<ul") ++
      Vector("\n* a", "\n* b", "\n** c", "\n# d", "\n; e : f", "\n: g", "\n*", "\n;:", "*", ":") ++
      Vector("<div>", "</div>", "<blockquote>", "</blockquote>", "<h2>", "</h2>", "<b>", "</b>") ++
      Vector("<table><tr><td>", "<td>", "</td>", "</table>", "\n{|\n|", "\n|", "\n|-\n|", "\n|}") ++
      Vector("\n", "\n", "\n\n", "h", "i j", "<LI\nvalue=2>", "<span title=\"*\">", "</span>")

  /** `count` texts of lists with marks and with tags of HTML. */
  def htmlLists(seed: Long, count: Int): Vector[String] =
    val random = Random(seed)
    Vector.fill(count):
      val length = 2 + random.nextInt(if random.nextInt(4) == 0 then 40 else 14)
      val start = one(random, Vector("<ul><li>", "\n* ", "<table><tr><td>", ""))
      start + Vector
        .fill(length)(one(random, if random.nextInt(8) == 0 then Texts else OfHtmlLists))
        .mkString

  private val OfHtmlTables =
    Vector("<table>", "<table>", "<table class=\"c\">", "</table>", "</table>", "<tr>", "<tr>") ++
      Vector(
        "</tr>",
        "<td>",
        "<td>",
        "<td>",
        "</td>",
        "<th>",
        "</th>",
        "<caption>",
        "</caption>"
      ) ++
      Vector("<TD\ncolspan=2>", "<td/>", "<table", "<tbody>", "<td title=\"||\">", "x", "y z") ++
      Vector("\n{|", "\n|}", "\n|-", "\n|", "\n!", "\n|+", "||", "|", "\n", "\n:{|")

  /** `count` texts of tables with marks and with tags of HTML. */
  def htmlTables(seed: Long, count: Int): Vector[String] =
    val random = Random(seed)
    Vector.fill(count):
      val length = 2 + random.nextInt(if random.nextInt(4) == 0 then 40 else 14)
      val start = one(random, Vector("\n{|\n|", "\n{|\n|-\n<td>", "<table><tr><td>", ""))
      start + Vector
        .fill(length)(one(random, if random.nextInt(6) == 0 then Texts else OfHtmlTables))
        .mkString

  private val OfWebLinks =
    Vector("[https://a.example ", "[https://a.example/b", "[//a.example c", "[", "]", "]", "]") ++
      Vector("https://b.example", "https://b.example/c", " https://b.example/(d", "mailto:e@f") ++
      Vector(
        " ",
        " ",
        " g",
        "''",
        "''''",
        "'",
        ".",
        ")",
        ",",
        ";",
        "|",
        "&lt;",
        "&amp;",
        "&nbsp;"
      ) ++
      Vector("<b>", "</b>", "<br />", "<span title=\"]\">", "</span>", "<nowiki>]</nowiki>") ++
      Vector("<!--c-->", "{{T|", "{{T| h", "}}", "}}", "[[i]]", "[[i|j]]", "\n", "\n* ", "\n; ") ++
      Vector("<ref>", "<ref>", "</ref>", "</ref>", "[[i|k", "[[Файл:C.jpg|thumb|", "|alt=m") ++
      Vector("{{lc:", "<", ">") ++
      Vector(
        " : ",
        "\n== ",
        " ==\n",
        "\n==",
        "==\n",
        "\n{|\n| ",
        "||",
        "\n|-\n| ",
        "\n|}\n",
        "\u3000",
        "\t",
        "\""
      )

  /** `count` texts of links to the web. */
  def webLinks(seed: Long, count: Int): Vector[String] =
    val random = Random(seed)
    Vector.fill(count):
      val length = 1 + random.nextInt(if random.nextInt(4) == 0 then 30 else 10)
      Vector.fill(length)(one(random, OfWebLinks)).mkString

  private val OfTags =
    Vector("<b>", "</b>", "<i>", "</i>", "<div>", "</div>", "<SPAN", "<br", "<li/>", "<dd />") ++
      Vector("<", "</", ">", ">", ">", "/>", "/", "b", "td", "foo", "<a", "<b/", "<th ", "</td") ++
      Vector("<q\r", "</q\f", "<ruby\f", "\r") ++
      Vector(
        " ",
        " ",
        "\n",
        "\t",
        " title=",
        " class = ",
        "id=",
        " data-a=",
        " STYLE=",
        " title"
      ) ++
      Vector("\"", "\"", "\"", "'", "'", "=", "c", "d e", "ї", "&amp;", "&lt;", "&#62;", "&b;") ++
      Vector("<!--f-->", "<!-- > -->", "{{T}}", "{{T}}", "[[i]]", "[[i|j]]", "|", "\u00a0", "]]")

  /** `count` texts of tags of HTML, in which no call has an argument. */
  def tags(seed: Long, count: Int): Vector[String] =
    val random = Random(seed)
    Vector.fill(count):
      val length = 2 + random.nextInt(if random.nextInt(4) == 0 then 40 else 14)
      Vector.fill(length)(one(random, OfTags)).mkString

  private val OfEmphasis =
    Vector.fill(4)(Vector("''", "'''", "'''''", "a", "b c", " ")).flatten ++
      Vector("'", "''''", "'''''''", "ї", "\n", "\n", "\n\n", "'<!--d-->'", "<!--e-->") ++
      Vector("[[f]]", "[[g|", "[[File:h.jpg|thumb|", "[[Category:I|", "]]", "]]", "|", "{{T}}") ++
      Vector("<ref>", "</ref>", "<b>", "</b>", "<i>", "</i>", "<br>", "<span title=\"", "\">") ++
      Vector("<nowiki>", "</nowiki>", "https://example.org/j", "[https://example.org ", "]") ++
      Vector("\n{|\n|", "\n|-\n|", "\n|+ ", "\n! ", "||", "!!", "\n|}\n", "\n== ", " ==\n") ++
      Vector("\n* ", "\n# ", "\n; ", " : ", "\n: ")

  /** `count` texts with bold and italic, in which no call has an argument. */
  def emphasis(seed: Long, count: Int): Vector[String] =
    val random = Random(seed)
    Vector.fill(count):
      val length = 2 + random.nextInt(if random.nextInt(4) == 0 then 40 else 14)
      Vector.fill(length)(one(random, OfEmphasis)).mkString

  private def one(random: Random, all: Vector[String]): String = all(random.nextInt(all.size))
