package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.lang.Character.UnicodeScript

import scala.annotation.tailrec

/** A run of one script: the code points from `start` until `end`, and its OpenType script tag. */
final case class ScriptRun(start: Int, end: Int, tag: String)

/** A text cut into runs of one script, as the JDK's shaper cuts it, each with its OpenType script
  * tag. A font's kerning is looked up per script and never crosses two runs, and the JDK adds the
  * runs' widths up one by one.
  */
object ScriptRuns:

  /** The tag of a text of no script, and of a script the measured fonts have no lookups for. */
  val Default: String = "DFLT"

  private val Tags: Map[UnicodeScript, String] = Map(
    UnicodeScript.CYRILLIC -> "cyrl",
    UnicodeScript.LATIN -> "latn",
    UnicodeScript.GREEK -> "grek"
  )

  private val NoScript: Set[UnicodeScript] = Set(UnicodeScript.COMMON, UnicodeScript.INHERITED)

  /** The text's runs, as the JDK's `sun.font.ScriptRun.next` cuts them: a character of no script
    * joins the run it is in, and the first run starts with any such characters before its first
    * letter. A closing bracket or quote is read in the script of its opening one (past any opening
    * ones left unclosed, which it drops), and closes the pair. When that script is the run's, it
    * stays in the run, and the opening bracket below the pair is dropped too, as the JDK's code
    * does; otherwise it starts the next run and, its pair closed, has no script there.
    */
  def runs(codePoints: Vector[Int]): Vector[ScriptRun] =
    val end = codePoints.indices.foldLeft(Cutting.Start)((state, index) =>
      state.next(index, codePoints(index))
    )
    if codePoints.isEmpty then Vector.empty
    else end.runs :+ ScriptRun(end.start, codePoints.size, tagOf(end.script))

  /** The brackets and quotes the JDK pairs, opening and closing. */
  private val Pairs: Vector[Pair] =
    Vector(
      "()",
      "<>",
      "[]",
      "{}",
      "«»",
      "‘’",
      "“”",
      "‹›",
      "〈〉",
      "《》",
      "「」",
      "『』",
      "【】",
      "〔〕",
      "〖〗",
      "〘〙",
      "〚〛"
    )
      .map(chars => Pair(chars.codePointAt(0), chars.codePointBefore(chars.length)))

  private final case class Pair(open: Int, close: Int)

  /** Entries a closing bracket kept in its run pops: its pair and the opening bracket below. */
  private val PoppedOnClose = 2

  /** An opening bracket or quote not yet closed: which pair, and the script of its run. */
  private final case class Opened(pair: Int, script: Option[UnicodeScript])

  private def scriptOf(codePoint: Int): Option[UnicodeScript] =
    if Shaping.passedOver(codePoint) then None
    else Option(UnicodeScript.of(codePoint)).filterNot(NoScript)

  private def tagOf(script: Option[UnicodeScript]): String =
    script.flatMap(Tags.get).getOrElse(Default)

  /** The runs cut so far, the run going on (its start and its script once a letter gave one) and
    * the opening brackets not yet closed, the latest first.
    */
  private final case class Cutting(
      runs: Vector[ScriptRun],
      start: Int,
      script: Option[UnicodeScript],
      opened: List[Opened]
  ):

    @tailrec def next(index: Int, codePoint: Int): Cutting =
      val opening = Pairs.indexWhere(_.open == codePoint)
      val closing = Pairs.indexWhere(_.close == codePoint)
      val stack =
        if opening >= 0 then Opened(opening, script) :: opened
        else if closing >= 0 then opened.dropWhile(_.pair != closing)
        else opened
      val own =
        if closing >= 0 then stack.headOption.fold(scriptOf(codePoint))(_.script)
        else scriptOf(codePoint)
      if script.isEmpty || own.isEmpty || script == own then
        val known =
          if script.isEmpty && own.isDefined then
            stack.map(entry => if entry.script.isEmpty then entry.copy(script = own) else entry)
          else stack
        // The JDK's search has popped the pair already, and it pops once more here: the opening
        // bracket below the pair goes too (`ScriptRun.next`).
        copy(
          script = script.orElse(own),
          opened = if closing >= 0 && known.nonEmpty then known.drop(PoppedOnClose) else known
        )
      else
        val popped = if closing >= 0 && stack.nonEmpty then stack.tail else stack
        Cutting(runs :+ ScriptRun(start, index, tagOf(script)), index, None, popped)
          .next(index, codePoint)

  private object Cutting:
    val Start: Cutting = Cutting(Vector.empty, 0, None, Nil)
