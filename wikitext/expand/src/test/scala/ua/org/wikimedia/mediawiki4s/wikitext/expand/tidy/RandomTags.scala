package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import scala.util.Random

/** HTML made at random of the tags that a page may have, half of them closed wrongly. */
object RandomTags:

  private val Inline = Vector("b", "i", "b", "i", "a", "span", "code", "small", "font", "s", "u")
    ++ Vector("abbr", "sub", "sup", "del", "ins", "em", "strong", "cite", "big", "tt", "ruby")
    ++ Vector("rt", "rp", "rb", "rtc", "bdi", "mark", "time")
  private val Blocks =
    Vector("div", "div", "p", "p", "blockquote", "center", "ul", "ol", "li", "li")
      ++ Vector("dl", "dt", "dd", "h2", "h3", "pre", "table", "figure", "figcaption")
  private val Cells = Vector("tr", "tr", "td", "td", "th", "caption", "table", "tbody", "thead")
  private val Single =
    Vector("<br />", "<hr />", "<wbr>", "<img src=\"a\">", "<br>", "</br>", "</p>")
      ++ Vector("<!-- a -->", "<meta property=\"a\">", "<link rel=\"a\">", "<style>b > a</style>")
  private val Texts = Vector("a", "b", " ", "\n", "x y", "&nbsp;", "&amp;", "\u00a0", "<", "&#x41;")
    ++ Vector("c\n", " d ", "&lt;", "&eacute;", "1", "\t")
  private val Attributes = Vector("", "", "", "", "", " id=\"a\"", " class='b c'", " title=x&y")
    ++ Vector(" typeof=\"mw:File\"", " id=a ID=b", " title=\"&quot;\u00a0<\"", "/", " hidden")

  def texts(seed: Long, count: Int): Vector[String] =
    val random = Random(seed)
    Vector.fill(count)(text(random))

  /** Beginnings after which the tags of the parts of tables count. */
  private val Tables = Vector("<table>", "<table><tr>", "<table><tr><td>", "<table><caption>")
    ++ Vector("<table><tr><td>a<table><tr><td>", "<b><table><tr><th>", "<div><table><tr></tr>")

  private def text(random: Random): String =
    val kind = random.nextInt(8)
    val names = kind match
      case 0 => Inline
      case 1 => Inline ++ Blocks ++ Blocks
      case 2 => Inline ++ Blocks ++ Cells ++ Cells ++ Cells
      case 3 => some(random, Inline, 3) ++ some(random, Blocks ++ Cells, 3)
      case 4 => some(random, Inline.take(6), 1) ++ some(random, Blocks, 2)
      case 5 => some(random, Inline, 2) ++ some(random, Blocks, 2)
      case _ => Cells ++ some(random, Inline, 2) ++ some(random, Blocks, 2)
    def pieces(left: Int, open: List[String]): LazyList[String] =
      if left == 0 then LazyList.empty
      else
        random.nextInt(10) match
          case 0 | 1 | 2                   => one(random, Texts) #:: pieces(left - 1, open)
          case 3 if random.nextInt(3) == 0 => one(random, Single) #:: pieces(left - 1, open)
          case 3 | 4 | 5 | 6               =>
            val name = one(random, names)
            s"<$name${one(random, Attributes)}>" #:: pieces(left - 1, name :: open)
          case _ if open.nonEmpty && random.nextBoolean() =>
            s"</${open.head}>" #:: pieces(left - 1, open.tail)
          case _ => s"</${one(random, names)}>" #:: pieces(left - 1, open)
    val most = if kind == 4 || kind == 5 then 80 else 24
    val beginning = if kind > 5 then one(random, Tables) else ""
    beginning + pieces(2 + random.nextInt(most), Nil).mkString

  private def one[A](random: Random, all: Vector[A]): A = all(random.nextInt(all.size))

  private def some[A](random: Random, all: Vector[A], count: Int): Vector[A] =
    Vector.fill(count)(one(random, all))
