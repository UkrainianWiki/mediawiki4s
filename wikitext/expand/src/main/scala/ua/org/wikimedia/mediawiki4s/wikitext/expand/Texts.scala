package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.title.FirstLetter

/** The functions that change a text's case or length, and the texts of the wiki's interface. */
private[expand] object Texts:

  val ById: Map[String, PlainCall => Result] = Map(
    "lc" -> (call => Result.Text(Marks.around(call.first)(_.toLowerCase(Locale.ROOT)))),
    "uc" -> (call => Result.Text(Marks.around(call.first)(_.toUpperCase(Locale.ROOT)))),
    "lcfirst" -> (call => Result.Text(FirstLetter.uncapitalised(call.first, languageOf(call)))),
    "ucfirst" -> (call => Result.Text(FirstLetter.capitalised(call.first, languageOf(call)))),
    "padleft" -> (call => Result.Text(padding(call) + call.first)),
    "padright" -> (call => Result.Text(call.first + padding(call))),
    "int" -> message
  )

  val Variables: Map[String, Run => String] = Map("!" -> (_ => "|"), "=" -> (_ => "="))

  private def languageOf(call: PlainCall): String = call.run.site.general.lang

  /** Up to this length a text is padded. */
  private val MostPadded = 500L

  /** Which argument gives the length, and which the text to pad with. */
  private val LengthAt = 1
  private val PaddingAt = 2

  private def padding(call: PlainCall): String =
    val pad = if call.has(PaddingAt) then Marks.removed(call(PaddingAt)) else "0"
    val length = PhpNumber.whole(call(LengthAt)).max(0).min(MostPadded).toInt - size(call.first)
    if pad.isEmpty || length <= 0 then ""
    else
      val characters = pad.codePoints.toArray
      String(Array.tabulate(length)(n => characters(n % characters.length)), 0, length)

  private def size(text: String): Int = text.codePointCount(0, text.length)

  private def message(call: PlainCall): Result =
    if call.first.isEmpty then Result.NotFound
    else
      val key = FirstLetter.uncapitalised(call.first.replace(' ', '_'), "")
      val text = call.run.site.messages
        .getOrElse(key, throw Unsupported(Problem.Kind.MessageNotKnown(key)))
      Result.Wikitext(Notices.filled(text, call.rest*))
