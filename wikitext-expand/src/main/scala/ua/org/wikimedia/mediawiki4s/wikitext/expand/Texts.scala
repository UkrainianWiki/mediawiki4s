package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.Locale

/** The functions that change a text's case or length, and the texts of the wiki's interface. */
private[expand] object Texts:

  val ById: Map[String, PlainCall => Result] = Map(
    "lc" -> (call => Result.Text(Marks.around(call.first)(_.toLowerCase(Locale.ROOT)))),
    "uc" -> (call => Result.Text(Marks.around(call.first)(_.toUpperCase(Locale.ROOT)))),
    "lcfirst" -> (call => Result.Text(first(call.first)(_.toLowerCase(Locale.ROOT)))),
    "ucfirst" -> (call => Result.Text(first(call.first)(titleCase))),
    "padleft" -> (call => Result.Text(padding(call) + call.first)),
    "padright" -> (call => Result.Text(call.first + padding(call))),
    "int" -> message
  )

  val Variables: Map[String, Run => String] = Map("!" -> (_ => "|"), "=" -> (_ => "="))

  /** `text` with `change` made on its first character. */
  private def first(text: String)(change: String => String): String =
    if text.isEmpty then ""
    else
      val end = text.offsetByCodePoints(0, 1)
      change(text.substring(0, end)) + text.substring(end)

  /** `character` as a word begins with it (`MB_CASE_TITLE`). */
  private def titleCase(character: String): String =
    val single = Character.toString(Character.toTitleCase(character.codePointAt(0)))
    val upper = character.toUpperCase(Locale.ROOT)
    val isWhole = single != character || Character.isTitleCase(character.codePointAt(0))
    if isWhole || upper.codePointCount(0, upper.length) == 1 then single
    else if character == WithApostrophe then upper
    else upper.take(1) + small(upper.drop(1))

  /** `ŉ`, the one that begins with no letter: both of its characters are capital ones. */
  private val WithApostrophe = "\u0149"

  /** What follows a capital: small letters, and a Greek iota under it. */
  private def small(text: String): String =
    text.replace('\u0399', '\u0345').toLowerCase(Locale.ROOT)

  /** Up to this length a text is padded. */
  private val MostPadded = 500L

  /** Which argument gives the length, and which the text to pad with. */
  private val LengthAt = 1
  private val PaddingAt = 2

  private def padding(call: PlainCall): String =
    val pad = if call.has(PaddingAt) then Marks.removed(call(PaddingAt)) else "0"
    val length = PhpNumber.whole(call(LengthAt)).min(MostPadded).toInt - size(call.first)
    if pad.isEmpty || length <= 0 then ""
    else
      val enough = pad * (length / size(pad) + 1)
      enough.substring(0, enough.offsetByCodePoints(0, length))

  private def size(text: String): Int = text.codePointCount(0, text.length)

  private def message(call: PlainCall): Result =
    if call.first.isEmpty then Result.NotFound
    else
      val key = first(call.first.replace(' ', '_'))(_.toLowerCase(Locale.ROOT))
      val text = call.run.site.messages
        .getOrElse(key, throw Unsupported(Problem.Kind.MessageNotKnown(key)))
      Result.Wikitext(Notices.filled(text, call.rest*))
