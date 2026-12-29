package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.Instant

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.Blanks
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Expander, PageState, Problem, Purpose}

/** Makes of a text what a wiki would save (`Parser::preSaveTransform`). */
final private[api] class SavedForm(expander: Expander):

  import SavedForm.*

  /** `text` as the page `title` would have it, `name` being its title without the namespace. One
    * with a signature is refused: nobody is logged in who could sign.
    */
  def of(
      text: String,
      title: PageTitle,
      name: String,
      now: Instant
  ): Either[ApiFailure, (String, Vector[Problem])] =
    val lines = text.replace("\u0000", "").replace("\r\n", "\n").replace('\r', '\n')
    val expansion = expander.expansionOf(
      title,
      withoutEnd(lines),
      now,
      Some(PageState.Unsaved),
      Purpose.Saving
    )
    Either.cond(
      !expansion.marked.contains("~~~"),
      (
        withoutEnd(expansion.marks.writtenOut(withWords(expansion.marked, name))),
        expansion.problems
      ),
      ApiFailure(
        "parse",
        Unsupported.Code,
        ApiText("Signatures are not supported here: nobody is logged in.")
      )
    )

private[api] object SavedForm:

  private def withoutEnd(text: String): String = text.stripSuffix(Blanks.trailing(text))

  // As in `Parser::pstPass2`: `Any` may stand in a title, `Prefix` in the name of a namespace.
  private val Any = """[ %!"$&'()*,\-./0-9:;=?@A-Z\\^_`a-z~+\x{80}-\x{10ffff}]"""
  private val Prefix = """[ _0-9A-Za-z\x{80}-\x{10ffff}-]"""

  private val InBrackets = s"""\\[\\[(:?$Prefix+:|:|)($Any+?)( ?\\($Any+\\))\\|]]""".r
  private val InWideBrackets = s"""\\[\\[(:?$Prefix+:|:|)($Any+?)( ?（$Any+）)\\|]]""".r
  private val BeforeComma =
    s"""\\[\\[(:?$Prefix+:|:|)($Any+?)( ?\\($Any+\\)|)((?:, |，|، )$Any+|)\\|]]""".r
  private val OnlyWords = s"""\\[\\[\\|($Any+)]]""".r

  private val PageInBrackets = s"""($Prefix+:|)$Any+?( \\($Any+\\))""".r
  private val PageWithComma = s"""($Prefix+:|)$Any+?(, $Any+|)""".r

  /** `text` with the words of its links `[[A (b)|]]` and `[[|A]]` written, on the page `name`. */
  private def withWords(text: String, name: String): String =
    if !text.contains("|]]") && !text.contains("[[|") then text
    else
      val first = InBrackets.replaceAllIn(text, "[[$1$2$3|$2]]")
      val second = InWideBrackets.replaceAllIn(first, "[[$1$2$3|$2]]")
      val third = BeforeComma.replaceAllIn(second, "[[$1$2$3$4|$2]]")
      val (before, after) = name match
        case PageInBrackets(prefix, end) => (prefix, end)
        case PageWithComma(prefix, end)  => (prefix, end)
        case _                           => ("", "")
      OnlyWords.replaceAllIn(
        third,
        link =>
          val words = link.group(1)
          val whole =
            if before.isEmpty && after.isEmpty then s"[[$words]]"
            else s"[[$before$words$after|$words]]"
          Regex.quoteReplacement(whole)
      )
