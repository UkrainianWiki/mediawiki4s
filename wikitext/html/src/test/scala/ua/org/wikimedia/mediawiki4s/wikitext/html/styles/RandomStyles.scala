package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import scala.util.Random

/** Style sheets made at random from the table of grammars: what it takes, and nearly that. */
final class RandomStyles(seed: Long):

  import ValueGrammar.*

  private val random = Random(seed)

  private def oneOf[A](all: Seq[A]): A = all(random.nextInt(all.length))

  /** A sheet about `properties`, each with a value that it may have, `broken` of them in 100
    * spoiled in one place.
    */
  def declarations(properties: Vector[String], broken: Int): String =
    val all = properties.map: name =>
      val value = of(CssGrammar.valueOf(name), Deep)
      s"$name:${if random.nextInt(Hundred) < broken then spoiled(value) else value}"
    all.mkString("p{", ";", "}")

  /** A value of the property `name`. */
  def value(name: String): String = of(CssGrammar.valueOf(name), Deep)

  /** A sheet with a rule whose prelude is made too. */
  def sheet(broken: Int): String =
    def part(name: String): String =
      val made = of(CssGrammar.preludeOf(name), Deep)
      if random.nextInt(Hundred) < broken then spoiled(made) else made
    def style: String = s"${part("selectors")}{${part("selectors").length}:a;color:red}"
    val all = Vector.fill(1 + random.nextInt(4)):
      random.nextInt(9) match
        case 0 => s"@media ${part("media")}{$style}"
        case 1 => s"@supports ${part("supports")}{$style}"
        case 2 => s"@page ${part("page")}{size:a4;color:red;@top-left{color:red}margin:1px}"
        case 3 => s"@keyframes ${part("keyframes")}{${part("keyframe")}{color:red}}"
        case 4 => s"@namespace ${part("namespace")};"
        case 5 =>
          "@font-face{font-family:TemplateStyles a;src:local(b);unicode-range:U+0-7f, u+4??}"
        case _ => style
    all.mkString(oneOf(Vector("", "\n", " ")))

  private val Deep = 5
  private val Hundred = 100

  private def of(grammar: ValueGrammar, deep: Int): String = grammar match
    case Word(words)   => cased(oneOf(words.toVector.sorted))
    case Mark(marks)   => oneOf(marks.toVector.sorted)
    case Choice(parts) =>
      of(if deep <= 0 then parts.minBy(height(_, heights)) else oneOf(parts), deep - 1)
    case InTurn(parts)          => parts.map(of(_, deep)).mkString(gap)
    case WithCommas(parts)      => parts.map(of(_, deep)).filter(_.nonEmpty).mkString(", ")
    case AnyOrder(parts, isAll) =>
      val some = random.shuffle(parts).take(if isAll then parts.length else 1 + random.nextInt(3))
      some.map(of(_, deep)).mkString(" ")
    case Repeated(part, least, most, hasCommas) =>
      val end = math.min(most.getOrElse(least + 3), least + 3)
      val times = if deep <= 0 then least else least + random.nextInt(end - least + 1)
      Vector.fill(times)(of(part, deep - 1)).mkString(if hasCommas then oneOf(Commas) else " ")
    case Inside(CssKind.SquareOpen, _, part) => s"[${of(part, deep - 1)}]"
    case Inside(_, names, part)              =>
      s"${if names.isEmpty then "" else oneOf(names.toVector.sorted)}(${of(part, deep - 1)})"
    case Named(name) =>
      CssGrammar.types.get(name) match
        case Some(grammar) => of(grammar, deep - 1)
        case None          => sample(name)

  /** How deep the types of `grammar` go at least, by what is known of each type. */
  private def height(grammar: ValueGrammar, known: Map[String, Int]): Int = grammar match
    case Choice(parts)           => parts.map(height(_, known)).min
    case InTurn(parts)           => parts.map(height(_, known)).max
    case WithCommas(parts)       => parts.map(height(_, known)).max
    case AnyOrder(parts, _)      => parts.map(height(_, known)).max
    case Repeated(part, 0, _, _) => 0
    case Repeated(part, _, _, _) => height(part, known)
    case Inside(_, _, part)      => 1 + height(part, known)
    case Named("nothing")        => Endless
    case Named(name)             => 1 + known.getOrElse(name, 0)
    case _                       => 0

  private val Endless = 1000

  private lazy val heights: Map[String, Int] =
    val endless = CssGrammar.types.map((name, _) => name -> Endless)
    Iterator
      .iterate(endless)(known =>
        CssGrammar.types.map((name, grammar) => name -> math.min(Endless, height(grammar, known)))
      )
      .drop(20)
      .next()

  private val Commas = Vector(",", ", ", " , ")

  private def gap: String = oneOf(Vector(" ", " ", " ", "", "/**/"))

  private def cased(word: String): String =
    if random.nextInt(20) == 0 then word.toUpperCase else word

  private def number: String =
    oneOf(Vector("0", "1", "2", "-1", "+3", "0.5", ".5", "-0", "0.0", "1e1", "100", "700", "50"))

  private def sample(name: String): String = name.takeWhile(_ != ':') match
    case "ident-token" | "custom-ident" => oneOf(Vector("a", "b-c", "é", "--d", "\\31 x", "none"))
    case "string-token"                 => oneOf(Vector("\"a\"", "'b\"c'", "''", "'\\a '"))
    case "number-token" | "zero-token"  => number
    case "integer-token" | "positive-integer" => oneOf(Vector("1", "2", "0", "+4"))
    case "signed-integer"                     => oneOf(Vector("+1", "-2"))
    case "unsigned-integer"                   => oneOf(Vector("1", "2"))
    case "hundreds"                           => oneOf(Vector("100", "900", "1000", "+100"))
    case "percentage-token"                   => s"$number%"
    case "dimension-token"                    => s"$number${oneOf(Vector("px", "x", "e3"))}"
    case "unit" => s"$number${cased(oneOf(name.dropWhile(_ != ':').drop(1).split(' ').toVector))}"
    case "flex" => s"${number}fr"
    case "comma-token"          => ","
    case "colon-token"          => ":"
    case "hex-colour"           => oneOf(Vector("#fff", "#1234", "#aBcdef", "#12345"))
    case "id"                   => oneOf(Vector("#a", "#b1", "#1"))
    case "custom-property"      => oneOf(Vector("--a", "--b-1", "--1"))
    case "feature-tag"          => oneOf(Vector("'smcp'", "'abc'"))
    case "int-n"                => oneOf(Vector("2n", "-3N"))
    case "int-n-minus"          => "2n-"
    case "int-n-minus-digits"   => "2n-1"
    case "n-minus-digits"       => "n-1"
    case "minus-n-minus-digits" => "-n-1"
    case "any-space"            => oneOf(Vector("", "", " "))
    case "space"                => oneOf(Vector(" ", "  ", "/**/ "))
    case "declaration"          =>
      oneOf(Vector("color:red", "display: grid", "a:b", "width:calc( 1px + 2px )"))
    case "url" | "url-string" => address(name)
    case _                    => ""

  private def address(kind: String): String =
    val path = oneOf(
      Vector("a/ab/C.png", "a/ab/C.svg", "../x.png", "a/ab/%43.svg?x", "thumb/a/ab/C")
    )
    val host = oneOf(Vector("https:", "https:", "", "http:")) +
      oneOf(Vector("//upload.wikimedia.org", "//upload.wikimedia.org", "//example.org"))
    val url = s"$host/wikipedia/commons/$path"
    if kind.startsWith("url-string") then s"\"$url\""
    else oneOf(Vector(s"url($url)", s"url(\"$url\")", s"url( '$url' )", s"src(\"$url\")"))

  /** `value` with one thing in it otherwise. */
  private def spoiled(value: String): String =
    val at = random.nextInt(value.length + 1)
    val (before, after) = value.splitAt(at)
    random.nextInt(6) match
      case 0 => before + after.drop(1)
      case 1 => before + oneOf(Junk) + after
      case 2 => before + after.dropWhile(_ != ' ').drop(1)
      case 3 => value.replaceFirst(" ", oneOf(Vector("", ",", " , ", "/", "  ", "/**/")))
      case 4 => s"$value ${value.takeWhile(_ != ' ')}"
      case _ => after + before

  private val Junk = Vector(
    " ",
    ",",
    "/",
    "+",
    "-",
    "(",
    ")",
    "[",
    "]",
    "!",
    "!important",
    "\\",
    "\"",
    "'",
    "\n",
    "#",
    "@",
    "%",
    "0",
    "e",
    "url(",
    "var(--a)",
    "calc(1 + 1)",
    "<",
    ">",
    "/*",
    "*/",
    "{",
    "}",
    "\u0000",
    "\u00a0",
    "é",
    "inherit",
    "1px",
    "\\0",
    "\\a ",
    "<!--",
    "-->",
    "u+1",
    "|",
    "*",
    ":",
    "\\110000 ",
    "\t"
  )
