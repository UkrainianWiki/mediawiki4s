package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.util.Random

/** Made-up pages that call templates, for comparing the expansion with MediaWiki. The same seed
  * gives the same pages.
  */
object Pages:

  private val Title = "ExampleWiki:Зразок сторінки/Частина один"
  private val Names = Vector("А", "Б", "В", "Г", "Ґ")
  private val Deepest = 4
  private val LongestPage = 1500

  /** Pages with up to five templates, which call one another and themselves. */
  def random(seed: Long, count: Int): Vector[PageCase] =
    val maker = Maker(Random(seed))
    cases(s"random-$seed", count)(maker.page -> maker.templates)

  /** Pages of one `#expr`, most of them without a mistake. */
  def expressions(seed: Long, count: Int): Vector[PageCase] =
    val maker = Maker(Random(seed))
    cases(s"expr-$seed", count)(s"{{#expr:${maker.expression(Deepest)}}}" -> Map.empty)

  /** Pages of one `formatnum` each. */
  def numbers(seed: Long, count: Int): Vector[PageCase] =
    val maker = LanguageCalls(Random(seed))
    cases(s"numbers-$seed", count)(maker.number -> Map.empty)

  /** Pages of one `plural` or `grammar` each. */
  def words(seed: Long, count: Int): Vector[PageCase] =
    val maker = LanguageCalls(Random(seed))
    cases(s"words-$seed", count)(maker.words -> Map.empty)

  /** Pages of one `#time` or one of its kin each. */
  def times(seed: Long, count: Int): Vector[PageCase] =
    val maker = LanguageCalls(Random(seed))
    cases(s"times-$seed", count)(maker.time -> Map.empty)

  private def cases(id: String, count: Int)(page: => (String, Map[String, String])) =
    Vector.tabulate(count): n =>
      val (text, pages) = page
      PageCase(s"$id-$n", Title, text, pages)

  private final class Maker(random: Random):

    def page: String = short(some(1, 4)(node(Deepest)))

    def templates: Map[String, String] =
      Names.take(random.nextInt(Names.size + 1)).map(name => s"Шаблон:$name" -> template).toMap

    private def template: String =
      if chance(12) then
        s"${oneOf("#REDIRECT", "#перенаправлення", "#Перенапр")} [[Шаблон:${oneOf(Names*)}]]"
      else
        val body = short(some(1, 3)(node(Deepest - 1)))
        random.nextInt(8) match
          case 0 => s"$body<noinclude>${node(1)}</noinclude>"
          case 1 => s"<includeonly>$body</includeonly>${node(1)}"
          case 2 => s"${node(1)}<onlyinclude>$body</onlyinclude>${node(1)}"
          case _ => body

    /** A text whose making went too deep is made again. */
    private def short(make: => String): String =
      Iterator.continually(make).find(_.length < LongestPage).getOrElse("")

    private def oneOf(from: String*): String = from(random.nextInt(from.size))

    private def chance(of: Int): Boolean = random.nextInt(of) == 0

    private def some(least: Int, most: Int)(make: => String): String =
      Vector.fill(least + random.nextInt(most - least + 1))(make).mkString

    private def word: String =
      oneOf("a", "b", "x", "ї", "Їжак", "1", "2", "01", "1.0", "", " ", "&#97;", "&eacute;", "😀")

    private def leaf: String = random.nextInt(10) match
      case 0 => oneOf("\n", " ", "\n\n", "\t")
      case 1 => oneOf("\n* ", "# ", ": ", ";", "*", "{|\n|}", "\n== h ==\n")
      case 2 => oneOf("<!-- c -->", "\n<!-- c -->\n", "=", "|", "'''b'''")
      case 3 => oneOf("[[x]]", "[[x|y]]", "[[Категорія:К]]", "https://example.org/a b")
      case _ => word

    private def node(depth: Int): String =
      if depth <= 0 then leaf
      else
        def in = inside(depth)
        random.nextInt(24) match
          case 0 | 1 | 2 | 3 => call(depth)
          case 4 | 5         => parameter(depth)
          case 6             => s"{{${hashed("if")}:$in|$in${some(0, 1)(s"|$in")}}}"
          case 7             => s"{{${hashed("ifeq")}:$in|$in|$in${some(0, 1)(s"|$in")}}}"
          case 8             => switch(depth)
          case 9             => s"{{#expr:${expression(depth)}}}"
          case 10            => s"{{#ifexpr:${expression(depth - 1)}|$in|$in}}"
          case 11            => s"{{#iferror:$in|$in${some(0, 1)(s"|$in")}}}"
          case 12            => s"{{#ifexist:${pageName(depth)}|$in|$in}}"
          case 13            => tag(depth)
          case 14            => casing(depth)
          case 15            => name(depth)
          case 16            => pathOrAddress(depth)
          case 17            => oneOf("{{DEFAULTSORT:", "{{СТАНДАРТНЕ_СОРТУВАННЯ:") + in + "}}"
          case 18            => s"{{${oneOf("formatnum", "FORMATNUM", "lc")}:$in}}"
          case 19            => s"{{plural:$in|$in|$in${some(0, 2)(s"|$in")}}}"
          case _             => leaf

    private def inside(depth: Int): String = some(0, 2)(node(depth - 1 - random.nextInt(2)))

    private def hashed(name: String): String = name match
      case "if"   => oneOf("#if", "#IF", "#якщо")
      case "ifeq" => oneOf("#ifeq", "#рівні", "# ifeq")
      case _      => s"#$name"

    private def argument(depth: Int): String =
      val space = oneOf("", "", " ", "\n")
      random.nextInt(5) match
        case 0 | 1 => s"|$space${inside(depth)}$space"
        case 2     => s"|${oneOf("1", "2", " 1 ")}=${inside(depth)}"
        case _     => s"|$space${oneOf("x", "ї", "x ")}=$space${inside(depth)}"

    private def pageName(depth: Int): String = random.nextInt(12) match
      case 0 => s"Шаблон:${oneOf(Names*)}"
      case 1 => s"template:${oneOf(Names*).toLowerCase}"
      case 2 => oneOf(":Шаблон:А", "Немає", "/x", "../x", ":x", "x#y", "[", "Файл:x", "x&amp;y")
      case 3 => node(depth - 1)
      case _ => oneOf(Names*)

    private def call(depth: Int): String =
      val before = oneOf("", "", "", "", "", " ", "safesubst:", "msg:", "msgnw:", "підст:", "raw:")
      s"{{$before${pageName(depth)}${some(0, 3)(argument(depth))}}}"

    private def parameter(depth: Int): String =
      val defaults = some(0, 2)(s"|${inside(depth)}")
      s"{{{${oneOf("1", "1", "2", "x", " x ", "ї", "3")}$defaults}}}"

    private def switch(depth: Int): String =
      val cases = some(0, 4):
        val label = oneOf(word, word, "#default", "#інакше", inside(depth))
        if chance(3) then s"|$label" else s"|$label=${inside(depth)}"
      s"{{#switch:${oneOf(word, inside(depth))}$cases}}"

    private def tag(depth: Int): String =
      val name = oneOf("ref", "ref", "nowiki", "poem", "b", "REF")
      random.nextInt(4) match
        case 0 => s"<$name${oneOf("", " name=a")}>${inside(depth)}</$name>"
        case 1 => s"<ref name=\"x y\" />"
        case _ =>
          val attribute = oneOf("", "|name=x", "|name = 'a b'", "|name=\"\"", "|a|b=c&d\"e")
          s"{{#tag:$name|${inside(depth)}$attribute}}"

    private def casing(depth: Int): String = random.nextInt(4) match
      case 0 =>
        s"{{${oneOf("padleft", "PADRIGHT")}:$word|${oneOf("3", "5", "x", "-1", "2.9")}" +
          s"${oneOf("", "|", "|ab", s"|$word")}}}"
      case 1 => s"{{${oneOf("urlencode", "anchorencode")}:${inside(depth)}${oneOf("", "")}}}"
      case _ => s"{{${oneOf("lc", "uc", "lcfirst", "ucfirst", "НР", "вр")}:${inside(depth)}}}"

    private def name(depth: Int): String =
      val variable = oneOf(
        "PAGENAME",
        "FULLPAGENAME",
        "SUBPAGENAME",
        "BASEPAGENAME",
        "ROOTPAGENAME",
        "TALKPAGENAME",
        "SUBJECTPAGENAME",
        "NAMESPACE",
        "TALKSPACE",
        "SUBJECTSPACE",
        "NAMESPACENUMBER",
        "НАЗВА_СТОРІНКИ"
      )
      val encoded = if chance(4) && variable.endsWith("NAME") then s"${variable}E" else variable
      random.nextInt(4) match
        case 0 => s"{{$encoded:${pageName(depth)}}}"
        case 1 => s"{{ns:${oneOf("10", "Template", "шаблон", "", "0", "-1", "99", "3x")}}}"
        case 2 => oneOf("{{!}}", "{{=}}", "{{CURRENTYEAR}}", "{{LOCALTIME}}", "{{SITENAME}}")
        case _ => s"{{$encoded}}"

    private def pathOrAddress(depth: Int): String = random.nextInt(3) match
      case 0 =>
        s"{{#titleparts:${oneOf("a/b/c", "Шаблон:x/y", inside(depth))}" +
          s"|${oneOf("", "1", "2", "-1", "x")}${oneOf("", "|2", "|-1", "|0")}}}"
      case 1 =>
        s"{{#rel2abs:${oneOf("../x", "./x", "x/y", "../../..", "/x/", inside(depth))}" +
          s"${oneOf("", "|a/b", "|a")}}}"
      case _ =>
        s"{{${oneOf("localurl", "fullurl", "canonicalurl", "localurle")}:${pageName(depth)}" +
          s"${oneOf("", "", "|a=b&c=ї", "|")}}}"

    def expression(depth: Int): String =
      if depth <= 0 || chance(4) then number
      else
        def e = expression(depth - 1)
        random.nextInt(16) match
          case 0 | 1 | 2 | 3   => s"$e${oneOf("+", "-", "*", "/", " + ", "−")}$e"
          case 4               => s"$e ${oneOf("mod", "fmod", "div", "round", "e", "^")} $e"
          case 5               => s"$e ${oneOf("and", "or", "AND")} $e"
          case 6               => s"$e${oneOf("<", ">", "=", "<=", ">=", "<>", "!=", "&lt;")}$e"
          case 7               => s"($e)"
          case 8               => s"-$e"
          case 9               => s"not $e"
          case 10              => s"${oneOf("abs", "floor", "ceil", "trunc", "sqrt")} $e"
          case 11              => s"$e round ${oneOf("0", "1", "2", "-1", "3")}"
          case 12              => oneOf("pi", "e", ".", "1.2.3", "()", "x", "1 2", "+", "")
          case 13 if chance(4) => s"{{{1|$e}}}"
          case _               => number

    private def number: String = random.nextInt(8) match
      case 0 => oneOf("0", "1", "2", "10", "100", "007", "1e3", "1e15", "1e-5")
      case 1 => (random.nextInt(2000000) / 100.0).toString
      case 2 => random.nextInt(Int.MaxValue).toString
      case 3 => s"${random.nextInt(100)}.${random.nextInt(100000)}5"
      case _ => random.nextInt(100).toString
