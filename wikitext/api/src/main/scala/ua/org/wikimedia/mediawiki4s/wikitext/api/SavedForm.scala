package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.Instant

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
        withoutEnd(expansion.marks.writtenOut(PipeWords.written(expansion.marked, name))),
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
