package ua.org.wikimedia.mediawiki4s.wikitext.expand.filter

import scala.util.Random

/** Texts made at random of the pieces that the filter of tags looks at. */
object RandomTexts:

  private val Names =
    Vector("b", "td", "li", "br", "link", "meta", "div", "font", "script", "BR", "a", "ol")
  private val Attributes =
    Vector(
      "id",
      "style",
      "title",
      "itemid",
      "itemscope",
      "itemprop",
      "href",
      "content",
      "class",
      "size"
    )
      ++ Vector(
        "aria-owns",
        "data-a",
        "data-mw-a",
        "data-é",
        "xmlns:a",
        "tabindex",
        "onclick",
        "ID",
        "cite"
      )
  private val Values =
    Vector(
      "a",
      "b c",
      " ",
      "\n",
      "&quot;",
      "&#9;",
      "&#x65;",
      "'",
      "\"",
      "=",
      "/",
      "_",
      "[[",
      "}",
      "''",
      "RFC"
    )
      ++ Vector(
        "http://",
        "HTTPS://",
        "mailto:",
        "//",
        "javascript:",
        "vbscript",
        "*/",
        "/*",
        "/* a */"
      )
      ++ Vector(
        "url",
        "(",
        ")",
        " url",
        ",url",
        "attr(",
        "expr",
        "ession",
        "\\",
        "\\65 ",
        "\\a",
        "\\'",
        "\\\n"
      )
      ++ Vector(
        "image",
        "-set",
        "src (",
        "accelerator",
        ":",
        "&#1;",
        "\u007f",
        "ї",
        "\u00a0",
        "&",
        "&amp;",
        "0",
        "<",
        ">"
      )
  private val Other = Vector(
    "<",
    ">",
    "<!--",
    "-->",
    "<!-- a -->",
    "\n",
    " ",
    "a",
    "&lt;",
    "/>",
    "</",
    "<!",
    "-- b -->"
  )

  def tags(seed: Long, count: Int): Vector[String] =
    val random = Random(seed)
    Vector.fill(count):
      Vector
        .fill(1 + random.nextInt(4))(if random.nextInt(3) == 0 then other(random) else tag(random))
        .mkString

  private def tag(random: Random): String =
    val attributes = Vector.fill(random.nextInt(4))(attribute(random)).mkString
    val ends = Vector(">", ">", ">", ">", "/>", " />", "")
    s"<${if random.nextInt(6) == 0 then "/" else ""}${one(random, Names)}$attributes${one(random, ends)}a"

  private def attribute(random: Random): String =
    val value = Vector.fill(random.nextInt(6))(one(random, Values)).mkString
    val written = random.nextInt(8) match
      case 0 => value
      case 1 => s"'$value'"
      case 2 => s"\"$value"
      case _ => s"\"${value.replace("\"", "")}\""
    val blank = one(random, Vector(" ", " ", " ", "\n", "", "/", "\t"))
    s"$blank${one(random, Attributes)}${one(random, Vector("=", "=", "=", "=", " = ", ""))}$written"

  private def other(random: Random): String =
    Vector.fill(1 + random.nextInt(5))(one(random, Other)).mkString

  private def one(random: Random, all: Vector[String]): String = all(random.nextInt(all.size))
