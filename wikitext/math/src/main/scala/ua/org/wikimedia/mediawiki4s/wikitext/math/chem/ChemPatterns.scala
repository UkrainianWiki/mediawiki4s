package ua.org.wikimedia.mediawiki4s.wikitext.math.chem

import java.util.regex.Pattern

import scala.annotation.tailrec

/** What a pattern has found.
  *
  * @param parts
  *   the text, or both arguments of a command, or the parts of a number
  * @param end
  *   where the rest begins
  */
final private[math] case class Found(parts: Vector[String], end: Int):

  def text: String = part(0)

  /** The part `index`, or nothing. */
  def part(index: Int): String = parts.lift(index).getOrElse("")

/** What a search costs, and how it ends when the braces are wrong. */
private[math] trait Work:
  def scanned(characters: Int): Unit

  /** For what makes mhchem throw an exception, after which MediaWiki reads the text as TeX. */
  def unreadable(): Nothing

/** What a transition of a machine waits for. */
private[math] trait ChemPattern:

  /** What stands at `at` in `text`, whose characters are bytes ([[Chemistry]]). */
  def find(text: String, at: Int, work: Work): Option[Found]

/** The patterns of `MhchemPatterns.php` by their names. None of them takes a longer time than the
  * text that it reads has bytes: where the original goes back, these are possessive.
  */
private[math] object ChemPatterns:

  def of(name: String): Option[ChemPattern] = all.get(name)

  def apply(name: String): ChemPattern =
    all.getOrElse(name, throw IllegalStateException(s"no pattern of chemistry is called $name"))

  /** A regular expression at a place. With one group in it that is what is found, with more all of
    * them are.
    *
    * @param isOfLetters
    *   whether the original reads letters and not bytes, and so finds nothing within a letter
    */
  final private class Regex(source: String, isOfLetters: Boolean = false) extends ChemPattern:
    private val pattern = Pattern.compile(source)

    def find(text: String, at: Int, work: Work): Option[Found] =
      if isOfLetters && at < text.length && Bytes.isWithinLetter(text.charAt(at)) then None
      else
        val matcher = pattern.matcher(text).region(at, text.length)
        Option.when(matcher.lookingAt()):
          val groups =
            (1 to matcher.groupCount).map(index => Option(matcher.group(index)).getOrElse(""))
          val parts =
            if groups.sizeIs > 1 then groups.toVector
            else Vector(groups.headOption.filter(_.nonEmpty).getOrElse(matcher.group))
          Found(parts, matcher.end)

  /** What a group begins or ends with. */
  private enum Edge:
    case Text(text: String)

    /** `\text{` */
    case Command

    /** `(aq`, before a bracket or a comma */
    case State

    /** The place before a brace. */
    case BeforeBrace

    /** The length of what stands at `at`. */
    def lengthAt(whole: String, at: Int): Option[Int] =
      this match
        case Text(text)  => Option.when(whole.startsWith(text, at))(text.length)
        case BeforeBrace => Option.when(whole.startsWith("{", at))(0)
        case Command     => found(CommandStart, whole, at)
        case State       => found(StateStart, whole, at)

    private def found(pattern: Pattern, whole: String, at: Int): Option[Int] =
      val matcher = pattern.matcher(whole).region(at, whole.length)
      Option.when(matcher.lookingAt())(matcher.end - at)

  private val CommandStart = Pattern.compile("\\\\[a-zA-Z]++\\{")
  private val StateStart = Pattern.compile("\\([a-z]{1,3}(?=[),])")

  /** What stands between two edges, with whole pairs of braces in it (`findObserveGroups`).
    *
    * @param before
    *   what stands before it and is left out
    * @param open
    *   what it begins with and keeps
    * @param isClosedWithin
    *   whether `close` belongs to it
    * @param second
    *   the group after it
    * @param isOne
    *   whether both are one text
    */
  final private case class Group(
      before: String,
      open: Edge,
      close: Edge,
      isClosedWithin: Boolean = false,
      second: Option[Group] = None,
      isOne: Boolean = false
  ) extends ChemPattern:

    def find(text: String, at: Int, work: Work): Option[Found] =
      val start = at + before.length
      for
        opened <- if text.startsWith(before, at) then open.lengthAt(text, start) else None
        closing <- closingFrom(text, start + opened, work)
        first = text.substring(start, if isClosedWithin then closing.after else closing.at)
        found <- second match
          case None        => Some(Found(Vector(first), closing.after))
          case Some(group) =>
            group
              .find(text, closing.after, work)
              .map: next =>
                val both = Vector(first, next.text)
                Found(if isOne then Vector(both.mkString) else both, next.end)
      yield found

    private final case class Closing(at: Int, after: Int)

    private def closingFrom(text: String, from: Int, work: Work): Option[Closing] =
      @tailrec def next(at: Int, open: Int): Option[Closing] =
        val length = if open == 0 && at < text.length then close.lengthAt(text, at) else None
        length match
          case Some(length)              => Some(Closing(at, at + length))
          case None if at >= text.length =>
            work.scanned(at - from)
            None
          case None =>
            text.charAt(at) match
              case '{'              => next(at + 1, open + 1)
              case '}' if open == 0 => work.unreadable()
              case '}'              => next(at + 1, open - 1)
              case _                => next(at + 1, open)
      val found = next(from, 0)
      found.foreach(closing => work.scanned(closing.at - from))
      found

  private object Group:
    import Edge.Text

    /** Without its edges: `{…}` gives what is in the braces. */
    def inside(open: String, close: String): Group = Group(open, Text(""), Text(close))

    /** With them, after `before`. */
    def whole(before: String, open: Edge, close: String): Group =
      Group(before, open, Text(close), isClosedWithin = true)

    /** The two arguments of `command`. */
    def pair(command: String, between: String = "}"): Group =
      Group(s"\\$command{", Text(""), Text(between), second = Some(inside("{", "}")))

    /** `\frac{a}{b}` after `before`, as one text. */
    def commandWithTwo(before: String): Group =
      whole(before, Edge.Command, "}").copy(
        second = Some(whole("", Text("{"), "}")),
        isOne = true
      )

  /** The first of `patterns` that finds something. */
  private def anyOf(patterns: ChemPattern*): ChemPattern =
    (text, at, work) =>
      patterns.iterator.map(_.find(text, at, work)).collectFirst { case Some(one) => one }

  /** `pattern` for a text that is not only `0`, which is nothing for PHP. */
  private def unlessNothing(pattern: ChemPattern): ChemPattern =
    (text, at, work) =>
      pattern
        .find(text, at, work)
        .filter: found =>
          !Set("", "0")(text.substring(at, found.end))

  /** `pattern`, which goes over the blanks at the place and may find nothing after them. */
  private def countingBlanks(pattern: ChemPattern): ChemPattern =
    val blanks = Pattern.compile(s"$AnyBlank++")
    (text, at, work) =>
      val matcher = blanks.matcher(text).region(at, text.length)
      if matcher.lookingAt() then work.scanned(matcher.end - at)
      pattern.find(text, at, work)

  /** `pattern` where `rest` follows it. */
  private def followedBy(pattern: ChemPattern, rest: Pattern): ChemPattern =
    (text, at, work) =>
      pattern
        .find(text, at, work)
        .filter: found =>
          rest.matcher(text).region(found.end, text.length).lookingAt()

  /** `pattern` where the text is not `other`. */
  private def unless(other: Pattern)(pattern: ChemPattern): ChemPattern =
    (text, at, work) =>
      if other.matcher(text).region(at, text.length).lookingAt() then None
      else pattern.find(text, at, work)

  /** An amount in dollars, as `$2n-1$`. */
  private val AmountInDollars: ChemPattern =
    val within = Pattern.compile(
      "\\$(?:\\(?[+-]?(?:[0-9]*+[a-z]?[+-])?[0-9]*+[a-z](?:[+-][0-9]*+[a-z]?)?\\)?|[+-])\\$"
    )
    (text, at, work) =>
      Dollars.find(text, at, work).filter(found => within.matcher(found.text).matches)

  private val SmallGreek =
    "alpha|beta|gamma|delta|epsilon|zeta|eta|theta|iota|kappa|lambda|mu|nu|xi|" +
      "omicron|pi|rho|sigma|tau|upsilon|phi|chi|psi|omega"
  private val Greek = s"$SmallGreek|Gamma|Delta|Theta|Lambda|Xi|Pi|Sigma|Upsilon|Phi|Psi|Omega"

  /** The end of a command: the blanks after it, `{}`, or no letter. */
  private def endOf(blank: String) = s"(?:$blank++|\\{\\}|(?![a-zA-Z]))"

  /** `\s` for bytes, and for letters, where it is any blank of Unicode. */
  private val Blank = "[\\t-\\r ]"
  private val AnyBlank = "(?:[\\t-\\r ]|\\u00c2[\\u0085\\u00a0]|\\u00e1\\u009a\\u0080|" +
    "\\u00e1\\u00a0\\u008e|\\u00e2\\u0080[\\u0080-\\u008a\\u00a8\\u00a9\\u00af]|" +
    "\\u00e2\\u0081\\u009f|\\u00e3\\u0080\\u0080)"

  /** Greek letters: α to ω, and with them Α to Ω. */
  private val SmallLetter = "(?:\\u00ce[\\u00b1-\\u00bf]|\\u00cf[\\u0080-\\u0089])"
  private val Letter = s"(?:$SmallLetter|\\u00ce[\\u0091-\\u00a9])"

  /** Any letter but a backslash and `_`, by its bytes. */
  private val OneLetter = "(?:[\\x00-\\x7f&&[^\\\\_]]|[\\u00c2-\\u00df][\\u0080-\\u00bf]|" +
    "[\\u00e0-\\u00ef][\\u0080-\\u00bf]{2}|[\\u00f0-\\u00f4][\\u0080-\\u00bf]{3})"

  private val Number = "[0-9]++(?:[,.][0-9]++)?+|[0-9]*+\\.[0-9]++"
  private val PlusMinus = "\\\\pm|\\$\\\\pm\\$|\\+-|\\+/-"
  private val Dollars = Group.whole("", Edge.Text("$"), "$")
  private val WithinDollars =
    anyOf(Group.inside("${", "}$"), Group.inside("$", "$"))

  private val all: Map[String, ChemPattern] = Map(
    "empty" -> Regex("\\z"),
    "else" -> Regex("[^\\n]"),
    "else2" -> Regex("[^\\n]"),
    "space" -> Regex(Blank),
    "space A" -> Regex(s"$Blank(?=[A-Z\\\\$$])"),
    "space$" -> Regex(s"$Blank\\z"),
    "a-z" -> Regex("[a-z]"),
    "x" -> Regex("x"),
    "x$" -> Regex("x\\z"),
    "i$" -> Regex("i\\z"),
    "letters" -> Regex(
      s"(?:[a-zA-Z?@]|$Letter|\\\\(?:$Greek)${endOf(AnyBlank)})++",
      isOfLetters = true
    ),
    "\\greek" -> Regex(s"\\\\(?:$Greek)${endOf(Blank)}"),
    "one lowercase latin letter $" -> Regex("([a-z])(?:[^a-zA-Z])?\\z"),
    "$one lowercase latin letter$ $" -> Regex("\\$([a-z])[^a-zA-Z]\\$\\z"),
    "one lowercase greek letter $" -> Regex(
      s"(?:\\$$?$SmallLetter\\$$?(?:$AnyBlank++|\\{\\})?+|" +
        s"\\$$?\\\\(?:$SmallGreek)$AnyBlank*+(?:\\$$(?:$AnyBlank*+|\\{\\})|\\{\\})?+)\\z",
      isOfLetters = true
    ),
    "digits" -> Regex("[0-9]++"),
    "-9.,9" -> Regex(s"[+-]?(?:$Number)"),
    "-9.,9 no missing 0" -> Regex("[+-]?[0-9]++(?:[.,][0-9]++)?+"),
    "(-)(9.,9)(e)(99)" -> countingBlanks(
      unlessNothing(
        Regex(
          s"(\\+-|\\+/-|\\+|-|\\\\pm$AnyBlank?)?($Number)?(\\((?:$Number)\\))?" +
            s"(?:(?:([eE])|$AnyBlank*+(\\*|x|\\\\times|\\u00c3\\u0097)$AnyBlank*+10\\^)" +
            "([+-]?[0-9]++|\\{[+-]?[0-9]++\\}))?",
          isOfLetters = true
        )
      )
    ),
    "(-)(9)^(-9)" -> Regex(
      s"(\\+-|\\+/-|\\+|-|\\\\pm$Blank?)?([0-9]++(?:[,.][0-9]++)?+|[0-9]*+(?:\\.[0-9]++)?+)" +
        "\\^([+-]?[0-9]++|\\{[+-]?[0-9]++\\})"
    ),
    "state of aggregation $" -> anyOf(
      followedBy(
        Group.whole("", Edge.State, ")"),
        Pattern.compile(s"\\z|[\\t-\\r ,;)\\]}]")
      ),
      Regex(s"\\((?:\\\\ca$Blank?)?\\$$[amothc]\\$$\\)")
    ),
    "_{(state of aggregation)}$" -> Regex("_\\{(\\([a-z]{1,3}\\))\\}"),
    "{[(" -> Regex("\\\\\\{|\\[|\\("),
    ")]}" -> Regex("\\)|\\]|\\\\\\}"),
    ", " -> Regex(s"[,;]$Blank*+"),
    "," -> Regex("[,;]"),
    "." -> Regex("\\."),
    ". __* " -> Regex(
      s"([.*]|\\u00e2\\u008b\\u0085|\\u00c2\\u00b7|\\u00e2\\u0080\\u00a2)$AnyBlank*+",
      isOfLetters = true
    ),
    "..." -> Regex("\\.\\.\\.(?!\\.)"),
    "^{(...)}" -> Group.inside("^{", "}"),
    "^($...$)" -> Group.whole("^", Edge.Text("$"), "$"),
    "^a" -> Regex(s"\\^([0-9]++|$OneLetter)", isOfLetters = true),
    "^\\x{}{}" -> Group.commandWithTwo("^"),
    "^\\x{}" -> Group.whole("^", Edge.Command, "}"),
    "^\\x" -> Regex(s"\\^(\\\\[a-zA-Z]++)$Blank*+"),
    "^(-1)" -> Regex("\\^(-?[0-9]++)"),
    "'" -> Regex("'"),
    "_{(...)}" -> Group.inside("_{", "}"),
    "_($...$)" -> Group.whole("_", Edge.Text("$"), "$"),
    // One byte, also of a letter that has more.
    "_9" -> Regex("_([+-]?[0-9]++|[^\\\\])"),
    "_\\x{}{}" -> Group.commandWithTwo("_"),
    "_\\x{}" -> Group.whole("_", Edge.Command, "}"),
    "_\\x" -> Regex(s"_(\\\\[a-zA-Z]++)$Blank*+"),
    "^_" -> Regex("\\^(?=_)|_(?=\\^)|[\\^_]\\z"),
    "{}^" -> Regex("\\{\\}(?=\\^)"),
    "{}" -> Regex("\\{\\}"),
    "{...}" -> Group.whole("", Edge.Text("{"), "}"),
    "{(...)}" -> Group.inside("{", "}"),
    "$...$" -> Dollars,
    "${(...)}$__$(...)$" -> WithinDollars,
    "=<>" -> Regex("[=<>]"),
    "#" -> Regex("#|\\u00e2\\u0089\\u00a1", isOfLetters = true),
    "+" -> Regex("\\+"),
    "-$" -> Regex(s"-(?=$AnyBlank|[_},;\\]/]|\\z|\\([a-z]++\\))", isOfLetters = true),
    "-9" -> Regex("-(?=[0-9])"),
    "- orbital overlap" -> Regex("-(?=(?:sp|[spd])(?:\\z|[\\t-\\r ,;)\\]}]))"),
    "-" -> Regex("-"),
    "pm-operator" -> Regex(PlusMinus),
    "operator" -> Regex(
      s"\\+|(?:<<|>>|[-=<>]|\\\\approx|\\$$\\\\approx\\$$)(?=$Blank|\\z|-?[0-9])"
    ),
    "arrowUpDown" -> Regex("(?:v|\\(v\\)|\\^|\\(\\^\\))(?=\\z|[\\t-\\r ,;)\\]}])"),
    "\\bond{(...)}" -> Group.inside("\\bond{", "}"),
    "->" -> Regex(
      "<->|<-->|->|<-|<=>>|<<=>|<=>|" +
        "\\u00e2\\u0086\\u0092|\\u00e2\\u009f\\u00b6|\\u00e2\\u0087\\u008c",
      isOfLetters = true
    ),
    "CMT" -> Regex("[CMT](?=\\[)"),
    "[(...)]" -> Group.inside("[", "]"),
    "1st-level escape" -> Regex(s"(&|\\\\\\\\|\\\\hline)$Blank*+"),
    "\\," -> Regex("\\\\[, ;:]"),
    "\\x{}{}" -> Group.commandWithTwo(""),
    "\\x{}" -> Group.whole("", Edge.Command, "}"),
    "\\ca" -> Regex(s"\\\\ca(?:$Blank++|(?![a-zA-Z]))"),
    "\\x" -> Regex(s"\\\\[a-zA-Z]++$Blank*+|\\\\[_&{}%]"),
    "orbital" -> Regex("(?:[0-9]{1,2}[spdfgh]|[0-9]{0,2}sp)(?=\\z|[^a-zA-Z])"),
    "others" -> Regex("[/~|]"),
    "\\frac{(...)}" -> Group.pair("frac"),
    "\\overset{(...)}" -> Group.pair("overset"),
    "\\underset{(...)}" -> Group.pair("underset"),
    "\\underbrace{(...)}" -> Group.pair("underbrace", between = "}_"),
    "\\color{(...)}" -> Group.inside("\\color{", "}"),
    "\\color{(...)}{(...)}" -> anyOf(
      Group.pair("color"),
      Group("\\color", Edge.Text("\\"), Edge.BeforeBrace, second = Some(Group.inside("{", "}")))
    ),
    "\\ce{(...)}" -> Group.inside("\\ce{", "}"),
    "\\pu{(...)}" -> Group.inside("\\pu{", "}"),
    "oxidation$" -> Regex(s"(?:[+-][IVX]++|(?:$PlusMinus)$Blank*+0)\\z"),
    "d-oxidation$" -> Regex(s"(?:[+-]?[IVX]++|(?:$PlusMinus)$Blank*+0)\\z"),
    "1/2$" -> Regex("[+-]?(?:[0-9]++|\\$[a-z]\\$|[a-z])/[0-9]++(?:\\$[a-z]\\$|[a-z])?\\z"),
    "amount" -> Amount,
    "amount2" -> Amount,
    "(KV letters)," -> Regex("(?:[A-Z][a-z]{0,2}|i)(?=,)"),
    "formula$" -> unless(Pattern.compile("\\([a-z]++\\)\\z"))(
      Regex(
        "(?:[a-z]|(?:[0-9 +,.()-]++[a-z])++[0-9 +,.()-]*+|(?:[a-z][0-9 +,.()-]++)++[a-z]?)\\z"
      )
    ),
    "uprightEntities" -> Regex("(?:pH|pOH|pC|pK|iPr|iBu)(?=\\z|[^a-zA-Z])"),
    "/" -> BlanksAround("/"),
    "//" -> BlanksAround("//"),
    "*" -> anyOf(BlanksAround("*"), BlanksAround("."))
  )

  /** A number or a letter before a formula, as `2`, `1/2`, `$2n-1$`. */
  private lazy val Amount: ChemPattern =
    val blanksBefore = s"(?=$Blank*+[A-Z])"
    anyOf(
      Regex(
        "(?:\\([+-]?[0-9]++/[0-9]++\\)|[+-]?(?:[0-9]++|\\$[a-z]\\$|[a-z])/[0-9]++|" +
          s"[+-]?[0-9]++[.,][0-9]++|[+-]?\\.[0-9]++|[+-]?[0-9]++)(?:[a-z]$blanksBefore)?|" +
          s"[+-]?[a-z]$blanksBefore|\\+(?!$Blank)"
      ),
      AmountInDollars
    )

  /** `sign` with the blanks around it. */
  final private class BlanksAround(sign: String) extends ChemPattern:
    def find(text: String, at: Int, work: Work): Option[Found] =
      val start = blanksEnd(text, at)
      work.scanned(start - at)
      Option.when(text.startsWith(sign, start)):
        Found(Vector(sign), blanksEnd(text, start + sign.length))

  @tailrec private def blanksEnd(text: String, at: Int): Int =
    if at < text.length && Bytes.isBlank(text.charAt(at)) then blanksEnd(text, at + 1) else at
