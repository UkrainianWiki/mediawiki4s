package ua.org.wikimedia.mediawiki4s.bots.oversight

import ua.org.wikimedia.mediawiki4s.bots.Masking
import ua.org.wikimedia.mediawiki4s.bots.Span

/** The one way the bot shows a text it read (a clean edit's preview, a page title): every sensitive
  * span masked in the whole text before any of it is cut away, so a cut never splits a string or
  * the name and leaves a part of it visible.
  */
private[oversight] object Display:

  /** What a preview shows when it holds no sensitive span: no page text at all, since nothing in it
    * was found to mask and the rest of the page is not the operator's to read here.
    */
  val NothingToShow: String = "(no match to show)"

  /** `text` with the spans of `strings` and, unless the name is `NotSensitive`, of the account
    * `name` masked, then cut to `context` characters around them ([[Masking.mask]]); without any
    * span, [[NothingToShow]]. A cut edge never falls inside a span: every span is masked whole, and
    * the text kept around one span takes in any span that starts within it.
    */
  def masked(text: String, strings: Matcher, level: NameLevel, name: String, context: Int): String =
    val found = spans(text, strings, level, name)
    if found.isEmpty then NothingToShow else Masking.mask(text, found, context)

  /** `text` with the same spans masked and nothing cut away (a title, shown whole). */
  def whole(text: String, strings: Matcher, level: NameLevel, name: String): String =
    Masking.mask(text, spans(text, strings, level, name), text.length)

  private def spans(
      text: String,
      strings: Matcher,
      level: NameLevel,
      name: String
  ): Vector[Span] =
    val named =
      if level == NameLevel.NotSensitive then Vector.empty else Matcher(Seq(name)).spans(text)
    strings.spans(text) ++ named
