package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import scala.util.Random

/** Random programs of loops, functions with shared variables, metatables, `...` and errors in
  * `pcall`. Each tells what it sees through `p`, whose texts it gives at the end. Its variables are
  * mostly of the kind that their letter says, so that most lines work and some do not.
  *
  * A program ends because each call and each pass takes a step of [[RandomPrograms.Prelude]]; the
  * steps are fewer than the 200 calls in one another that C allows. A text is never joined with one
  * that may be as long, so none grows beyond measure.
  */
private[vm] final class RandomPrograms(random: Random):
  import RandomPrograms.*

  def next(): String =
    val (lines, _) = (1 to 6 + random.nextInt(8)).foldLeft((Vector.empty[String], Start)):
      case ((before, around), _) =>
        val (line, added) = statement(around)
        // One that adds nothing may fail alone
        val shown = if added.isEmpty && percent(80) then alone(line) else line
        (before :+ shown, around.and(added*))
    s"$Prelude\np(pcall(function()\n${lines.mkString("\n")}\nend))\nreturn out"

  private def alone(line: String): String = s"p(pcall(function() $line end))"

  private def oneOf[A](from: Seq[A]): A = from(random.nextInt(from.size))
  private def percent(chance: Int): Boolean = random.nextInt(100) < chance

  /** A blank, at times with the end of a line. */
  private def gap: String = if percent(3) then "\n" else " "

  // Names

  private def fresh(letter: String): String = s"$letter${1 + random.nextInt(3)}"

  /** A variable of the kind `letter`, else a global one. */
  private def variable(letter: String, around: Around): String =
    val known = around.names.filter(_.startsWith(letter))
    if known.isEmpty || percent(8) then
      s"${letter.toUpperCase}${1 + random.nextInt(if letter == "t" then 3 else 2)}"
    else oneOf(known)

  private def anyVariable(around: Around): String = variable(oneOf(Letters), around)

  // Expressions

  private def number(deep: Int, around: Around): String =
    if deep <= 0 || percent(35) then if percent(50) then variable("n", around) else oneOf(Numbers)
    else
      random.nextInt(10) match
        case 0 | 1 | 2 | 3 =>
          val operator = oneOf(Vector("+", "-", "*", "/", "%", "^"))
          s"(${any(deep - 1, around, "n")}$gap$operator$gap${any(deep - 1, around, "n")})"
        case 4 => s"-${any(deep - 1, around, "n")}"
        case 5 => s"#${any(deep - 1, around, "t")}"
        case 6 =>
          s"${number(deep - 1, around)}$gap${oneOf(Vector("+", "*", "-"))} ${oneOf(Numbers)}"
        case 7 => s"select('#', ${values(deep - 1, around)})"
        case 8 => s"tonumber(${any(deep - 1, around, "s")})"
        case _ => call(deep - 1, around)

  private def text(deep: Int, around: Around): String = random.nextInt(6) match
    case 0 | 1 => oneOf(Texts)
    case 2     => variable("s", around)
    case 3     => s"type(${any(deep - 1, around)})"
    case 4     => s"tostring(${any(deep - 1, around)})"
    case _     =>
      // One side only may be long
      val short = oneOf(Texts ++ Numbers :+ "Nada")
      val other = any(deep - 1, around, "s")
      if percent(50) then s"($short$gap..$gap$other)" else s"($other$gap..$gap$short)"

  private def truth(deep: Int, around: Around): String = random.nextInt(8) match
    case 0 | 1 | 2 =>
      val relation = oneOf(Vector("==", "~=", "<", "<=", ">", ">="))
      val kind = oneOf(Vector("n", "n", "s", "t"))
      s"(${any(deep - 1, around, kind)}$gap$relation$gap${any(deep - 1, around, kind)})"
    case 3 => s"not ${any(deep - 1, around)}"
    case 4 => "true"
    case 5 => "false"
    case 6 => s"rawequal(${any(deep - 1, around)}, ${any(deep - 1, around)})"
    case _ => any(deep - 1, around)

  private def table(deep: Int, around: Around): String = random.nextInt(8) match
    case 0 | 1 | 2 | 3 => variable("t", around)
    case 4             => metatabled(deep - 1, around)
    case _             => constructor(deep - 1, around)

  private def constructor(deep: Int, around: Around): String =
    val fields = Vector.fill(random.nextInt(5)):
      random.nextInt(5) match
        case 0 | 1 => s"${oneOf(Fields)} = ${any(deep, around)}"
        case 2     => s"[${key(around)}] = ${any(deep, around)}"
        case _     => any(deep, around)
    val last = Option.when(percent(20))(if around.hasMore then "..." else call(deep, around))
    s"{${(fields ++ last).mkString(s",$gap")}}"

  private def metatabled(deep: Int, around: Around): String =
    val events = Vector.fill(1 + random.nextInt(4)):
      val event = oneOf(Events)
      val value =
        if event == "__index" && percent(40) then table(deep, around)
        else if percent(4) then any(deep, around)
        else function(deep, around)
      s"$event = $value"
    s"setmetatable(${constructor(deep, around)}, {${events.mkString(", ")}})"

  /** Never a table or a function, whose places in a table go by their addresses. */
  private def key(around: Around): String = random.nextInt(8) match
    case 0 | 1 | 2 => oneOf(Fields).mkString("'", "", "'")
    case 3 | 4     => oneOf(Vector("1", "2", "3", "4", "1.5", "true"))
    case 5         => s"tostring(${anyVariable(around)})"
    case 6         => around.names.find(_.startsWith("k")).getOrElse("1")
    case _         => if percent(10) then oneOf(Vector("nil", "0/0", "Nada")) else "2"

  private def indexed(deep: Int, around: Around): String =
    val base = if percent(80) then variable("t", around) else s"(${table(deep - 1, around)})"
    val after = if percent(50) then s"$gap.${oneOf(Fields)}" else s"[${key(around)}]"
    if percent(12) then s"$base$after.${oneOf(Fields)}" else s"$base$after"

  private def function(deep: Int, around: Around): String =
    val parameters = oneOf(Vector(Vector("v1"), Vector("t1", "n1"), Vector("v1", "v2"), Vector()))
    s"function(${signature(parameters, deep, around)}"

  /** From the parameters to `end`. */
  private def signature(parameters: Vector[String], deep: Int, around: Around): String =
    val hasMore = percent(30)
    val all = if hasMore then parameters :+ "..." else parameters
    val inside = Around(around.names ++ parameters, hasMore, inLoop = false)
    s"${all.mkString(", ")}) F()$gap${block(inside, 1 + random.nextInt(2).min(deep.max(0)))} ${result(deep - 1, inside)} end"

  private def result(deep: Int, around: Around): String =
    if percent(15) then "" else s"return ${values(deep, around)}"

  private def call(deep: Int, around: Around): String = random.nextInt(12) match
    case 0 => s"${variable("t", around)}$gap:${oneOf(Fields)}(${values(deep - 1, around)})"
    case 1 => s"${indexed(deep, around)}(${values(deep - 1, around)})"
    case 2 => s"(${function(deep - 1, around)})(${values(deep - 1, around)})"
    case 3 => s"pcall(${any(deep - 1, around, "f")}, ${values(deep - 1, around)})"
    case 4 =>
      s"xpcall(${any(deep - 1, around, "f")}, ${
          if percent(70) then "function(e) return e end" else any(deep - 1, around, "f")
        })"
    case 5 =>
      val name = oneOf(
        Vector("next", "unpack", "getmetatable", "rawget", "type", "assert", "select")
      )
      s"$name(${any(deep - 1, around, "t")}, ${any(deep - 1, around, "n")})"
    case 6 => s"${variable("f", around)}${oneOf(Vector("{}", "'x'", "{1, 2}"))}"
    case 7 => s"${variable("t", around)}(${values(deep - 1, around)})"
    case _ => s"${variable("f", around)}(${values(deep - 1, around)}$gap)"

  private def any(deep: Int, around: Around): String = any(deep, around, oneOf(Letters))

  /** An expression, mostly of the kind `letter`. */
  private def any(deep: Int, around: Around, letter: String): String =
    if deep <= 0 then if percent(60) then variable(letter, around) else oneOf(Simple)
    else
      random.nextInt(20) match
        case 0 => "nil"
        case 1 => s"(${call(deep - 1, around)})"
        case 2 => indexed(deep, around)
        case 3 => s"(${any(deep - 1, around)} and ${any(deep - 1, around)})"
        case 4 => s"(${any(deep - 1, around)} or ${any(deep - 1, around)})"
        case 5 =>
          if around.hasMore then oneOf(Vector("...", "arg.n", "arg")) else anyVariable(around)
        case 6 => truth(deep, around)
        case 7 => call(deep, around)
        case _ =>
          letter match
            case "n" => number(deep, around)
            case "s" => text(deep, around)
            case "t" => table(deep, around)
            case "f" => if percent(60) then variable("f", around) else function(deep - 1, around)
            case _   => anyVariable(around)

  private def values(deep: Int, around: Around): String =
    Vector.fill(1 + random.nextInt(3))(any(deep, around)).mkString(s",$gap")

  // Statements

  private def block(around: Around, count: Int): String =
    val lines = Vector.newBuilder[String]
    (1 to count).foldLeft(around): (known, _) =>
      val (line, added) = statement(known)
      lines += line
      known.and(added*)
    val end = Option.when(around.inLoop && percent(15))("break")
    (lines.result() ++ end).mkString(if percent(20) then " " else "\n")

  /** A statement, and the variables that it adds. */
  private def statement(around: Around): (String, Vector[String]) =
    def plain(line: String) = (line, Vector.empty[String])
    random.nextInt(24) match
      case 0 | 1 | 2 | 3 =>
        val letter = oneOf(Letters)
        val name = fresh(letter)
        (s"local $name$gap=$gap${any(3, around, letter)}", Vector(name))
      case 4 =>
        val names = Vector(fresh("v"), fresh("n"))
        (s"local ${names.mkString(", ")} = ${values(2, around)}", names)
      case 5 =>
        val name = fresh("f")
        val parameters = oneOf(Vector(Vector("n1"), Vector("v1", "t1"), Vector()))
        (s"local function $name(${signature(parameters, 2, around.and(name))}", Vector(name))
      case 6 =>
        val method = oneOf(Vector(".", ":"))
        val inside = if method == ":" then around.and("self") else around
        plain(
          s"function ${variable("t", around)}$method${oneOf(Fields)}(${signature(Vector("v1"), 2, inside)}"
        )
      case 7 | 8 =>
        val letter = oneOf(Letters)
        plain(s"${variable(letter, around)}$gap=$gap${any(3, around, letter)}")
      case 9 | 10 => plain(s"${target(around)}$gap=$gap${any(2, around)}")
      case 11     =>
        val targets = Vector(anyVariable(around), target(around), anyVariable(around))
        plain(s"${random.shuffle(targets).mkString(", ")} = ${values(2, around)}")
      case 12 =>
        val otherwise = if percent(50) then s"\nelse ${inner(around)}" else ""
        val between =
          if percent(30) then s"\nelseif ${truth(2, around)} then ${inner(around)}" else ""
        plain(s"if ${truth(3, around)}${gap}then ${inner(around)}$between$otherwise end")
      case 13 =>
        val bounds = Vector.fill(2 + random.nextInt(2)):
          if percent(85) then oneOf(Vector("1", "3", "-1", "0.5", "5")) else number(1, around)
        plain(s"for k1 = ${bounds.mkString(s",$gap")}${gap}do F() ${loop(around.and("k1"))} end")
      case 14 | 15 =>
        val walked = any(2, around, "t")
        val list = random.nextInt(8) match
          case 0     => s"next, $walked"
          case 1 | 2 => s"ipairs($walked)"
          // Of a value that cannot be called Lua tells a name by chance, see DECISIONS.md
          case 3 =>
            val function = variable("f", around)
            s"type($function) == 'function' and $function or next, {}"
          case _ => s"pairs($walked)"
        plain(s"for v1, v2 in $list do F() ${loop(around.and("v1", "v2"))} end")
      case 16 => plain(s"while ${truth(2, around)} do F() ${loop(around)} end")
      case 17 =>
        plain(
          s"repeat F() local v3 = ${any(2, around)} ${loop(around.and("v3"))} until ${truth(2, around.and("v3"))}"
        )
      case 18 => plain(s"p(pcall(function() ${inner(around.copy(hasMore = false))} end))")
      case 19 => plain(s"do ${inner(around)} end")
      case 20 => plain(s"local _ = ${call(2, around)}")
      case 21 =>
        val level = if percent(50) then "" else s", ${random.nextInt(4)}"
        plain(s"if ${truth(2, around)} then error(${any(1, around, "s")}$level) end")
      case _ => plain(s"p(${values(2, around)})")

  private def target(around: Around): String =
    val made = indexed(1, around)
    // Else the line would go on the one before
    if made.startsWith("(") then variable("t", around) + s".${oneOf(Fields)}" else made

  private def inner(around: Around): String =
    block(around.copy(inLoop = false), 1 + random.nextInt(2))

  private def loop(around: Around): String =
    block(around.copy(inLoop = true), 1 + random.nextInt(2))

private object RandomPrograms:

  private val Prelude =
    """local out, steps = '', 150
      |local function F() steps = steps - 1 if steps < 0 then error('no steps', 0) end end
      |local function p(...)
      |for i = 1, select('#', ...) do out = out .. tostring((select(i, ...))) .. '|' end out = out .. '\n'
      |end
      |N1, N2, S1, S2, V1 = 3, 0.5, 'x', '12', true
      |T1, T2 = {a = 1, b = 'b', n = 2, 5, 6, 7}, {x = function(...) return ... end, c = {a = {}}}
      |T3 = setmetatable({}, {__index = T1, __call = function(self, v) return v end})
      |F1, F2 = function(v, w) F() return v, w end, function() F() N1 = N1 + 1 return N1 end""".stripMargin

  /** The local variables in reach, and whether `...` and `break` can be used. */
  private final case class Around(names: Vector[String], hasMore: Boolean, inLoop: Boolean):
    def and(more: String*): Around = copy(names = names ++ more)

  private val Start = Around(Vector.empty, hasMore = false, inLoop = false)

  /** Numbers, texts, tables, functions and any values. */
  private val Letters = Vector("n", "s", "t", "f", "v")
  private val Fields = Vector("a", "b", "c", "x", "n")
  private val Numbers = Vector("0", "1", "2", "3", "10", "0.5", "1e3", "-1", "7", "0x10")
  private val Texts = Vector("'a'", "'b'", "''", "'10'", "' 2 '", "'0x1p1'", "[[c]]", "'z\\0y'")
  private val Simple = Vector("nil", "true", "1", "2", "'a'", "'5'", "{}", "0")
  private val Events = Vector(
    "__index",
    "__index",
    "__newindex",
    "__call",
    "__add",
    "__sub",
    "__div",
    "__unm",
    "__concat",
    "__eq",
    "__lt",
    "__le",
    "__len",
    "__tostring",
    "__pairs",
    "__ipairs",
    "__metatable"
  )
