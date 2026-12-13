package ua.org.wikimedia.mediawiki4s.bots.oversight

import ua.org.wikimedia.mediawiki4s.bots.Masking

/** The one way the bot shows a text it read (a clean edit's preview, a page title): every sensitive
  * span masked in the whole text before any of it is cut away, so a cut never splits a string or
  * the name and leaves a part of it visible.
  */
private[oversight] object Display:

  /** `text` with the spans of `strings` and, unless the name is `NotSensitive`, of the account
    * `name` masked, then cut to `context` characters around them ([[Masking.mask]]). A cut edge
    * never falls inside a span: every span is masked whole, and the text kept around one span takes
    * in any span that starts within it.
    */
  def masked(text: String, strings: Matcher, level: NameLevel, name: String, context: Int): String =
    val named =
      if level == NameLevel.NotSensitive then Vector.empty else Matcher(Seq(name)).spans(text)
    Masking.mask(text, strings.spans(text) ++ named, context)

  /** [[masked]] with nothing cut away. */
  def whole(text: String, strings: Matcher, level: NameLevel, name: String): String =
    masked(text, strings, level, name, text.length)
