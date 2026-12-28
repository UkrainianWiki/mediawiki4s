package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import scala.annotation.tailrec

/** What a value may be, as the standards of CSS write it.
  *
  * Beside what they have, `a , b` is parts with commas between, where a part that is not there
  * takes its comma with it, and white space has names of its own.
  */
private[styles] enum ValueGrammar:

  /** One of these identifiers, in any case. */
  case Word(words: Set[String])

  /** One of these characters. */
  case Mark(marks: Set[String])

  /** What is called `<name>`: a type of the table, or what only code can tell. */
  case Named(name: String)

  /** The first that fits. */
  case Choice(parts: Vector[ValueGrammar])

  case InTurn(parts: Vector[ValueGrammar])
  case WithCommas(parts: Vector[ValueGrammar])

  /** Each at most once in any order: all of them, or only some. */
  case AnyOrder(parts: Vector[ValueGrammar], isAll: Boolean)

  /** `most` is `None` where there is no end; `hasCommas` when one stands between any two. */
  case Repeated(part: ValueGrammar, least: Int, most: Option[Int], hasCommas: Boolean)

  /** A function called by one of `names`, or brackets that open with `open`. */
  case Inside(open: CssKind, names: Set[String], part: ValueGrammar)

private[styles] object ValueGrammar:

  /** Reads a line of the table of grammars. One that does not read is an error of the table. */
  def parsed(line: String): ValueGrammar =
    val lexemes = Lexeme.findAllIn(line).toVector
    if lexemes.mkString.filter(_ != ' ') != line.filter(_ != ' ') then fail(line)
    val (grammar, end) = Reading(line, lexemes).element(0)
    if end != lexemes.length then fail(line)
    grammar

  private def fail(line: String): Nothing =
    throw IllegalArgumentException(s"no grammar of a value: $line")

  private val Lexeme =
    ("'[^']+'|<[^<>]+>|[-a-z0-9/]+\\(|[-a-z0-9]+|\\\\\\[|\\\\\\]|#?\\{[0-9]+,[0-9]*\\}|" +
      "\\|\\||&&|[\\[\\]()|,?*+#]").r

  private val Range = "(#?)\\{([0-9]+),([0-9]*)\\}".r

  final private class Reading(line: String, lexemes: Vector[String]):

    private def at(n: Int): String = lexemes.lift(n).getOrElse(fail(line))

    /** The part that begins at `n` with how often it may stand, and where the next begins. */
    def element(n: Int): (ValueGrammar, Int) =
      val (part, end) = one(n)
      often(part, end)

    @tailrec private def often(part: ValueGrammar, n: Int): (ValueGrammar, Int) =
      lexemes.lift(n) match
        case Some("?")                        => often(Repeated(part, 0, Some(1), false), n + 1)
        case Some("*")                        => often(Repeated(part, 0, None, false), n + 1)
        case Some("+")                        => often(Repeated(part, 1, None, false), n + 1)
        case Some("#")                        => often(Repeated(part, 1, None, true), n + 1)
        case Some(Range(commas, least, most)) =>
          often(Repeated(part, least.toInt, most.toIntOption, commas.nonEmpty), n + 1)
        case _ => (part, n)

    private def one(n: Int): (ValueGrammar, Int) = at(n) match
      case "["                          => group(n + 1)
      case "("                          => closed(CssKind.RoundOpen, Set.empty, n + 1, ")")
      case "\\["                        => closed(CssKind.SquareOpen, Set.empty, n + 1, "\\]")
      case name if name.startsWith("<") => (Named(name.drop(1).dropRight(1)), n + 1)
      case mark if mark.startsWith("'") => (Mark(Set(mark.drop(1).dropRight(1))), n + 1)
      case name if name.endsWith("(")   =>
        closed(CssKind.Function, name.dropRight(1).split('/').toSet, n + 1, ")")
      case word if word.head.isLetterOrDigit || word.head == '-' => (Word(Set(word)), n + 1)
      case _                                                     => fail(line)

    private def closed(
        open: CssKind,
        names: Set[String],
        n: Int,
        close: String
    ): (ValueGrammar, Int) =
      val (part, end) = element(n)
      if at(end) != close then fail(line)
      (Inside(open, names, part), end + 1)

    /** The parts up to the `]`, all with the same sign between them. */
    private def group(n: Int): (ValueGrammar, Int) =
      val (first, second) = element(n)
      val sign = at(second)
      val isSign = Signs(sign)
      @tailrec def from(n: Int, so: Vector[ValueGrammar]): (Vector[ValueGrammar], Int) =
        if at(n) == "]" then (so, n + 1)
        else if isSign && at(n) != sign then fail(line)
        else
          val (part, end) = element(if isSign then n + 1 else n)
          from(end, so :+ part)
      val (parts, end) = from(second, Vector(first))
      val grammar = sign match
        case "|"  => choice(parts)
        case "||" => AnyOrder(parts, isAll = false)
        case "&&" => AnyOrder(parts, isAll = true)
        case ","  => WithCommas(parts)
        case _    => InTurn(parts)
      (grammar, end)

  private val Signs = Set("|", "||", "&&", ",")

  /** Words, or characters, to choose from are looked up at once. */
  private def choice(parts: Vector[ValueGrammar]): ValueGrammar =
    val words = parts.collect { case Word(words) => words }
    val marks = parts.collect { case Mark(marks) => marks }
    if words.length == parts.length then Word(words.flatten.toSet)
    else if marks.length == parts.length then Mark(marks.flatten.toSet)
    else Choice(parts)
