package ua.org.wikimedia.mediawiki4s.title

import java.util.Locale

/** The words of a wiki's markup, which differ from wiki to wiki by its language and extensions: the
  * names of its `extensionTags` (`ref`, in lower case and without `<` and `>`), the words that call
  * its parser `functions` (without a closing colon) and name its `variables`, and the `protocols`
  * an external link may begin with (`https://`, `mailto:`), as the wiki lists them. A function's
  * word has a `#` only where the wiki's own word has one, though a page writes most functions with
  * it (`{{#if:`), and the wiki does not tell which.
  *
  * `wiki.site.markupWords` asks a wiki for its own.
  */
final case class MarkupWords(
    extensionTags: Set[String],
    functions: Set[MarkupWords.Word],
    variables: Set[MarkupWords.Word],
    protocols: Vector[String]
)

object MarkupWords:

  /** A magic word as a page may write it: its `text`, and whether its case matters. */
  final case class Word(text: String, caseSensitive: Boolean):

    /** Whether `written` is this word. */
    def matches(written: String): Boolean =
      if caseSensitive then written == text
      else written.toLowerCase(Locale.ROOT) == text.toLowerCase(Locale.ROOT)
