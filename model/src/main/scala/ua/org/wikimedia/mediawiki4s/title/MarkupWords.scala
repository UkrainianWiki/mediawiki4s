package ua.org.wikimedia.mediawiki4s.title

import java.util.Locale

/** The words of a wiki's markup, which differ from wiki to wiki by its language and extensions: the
  * names of its `extensionTags` (`ref`, in lower case and without `<` and `>`), the words that call
  * its parser `functions` (without a closing colon) and name its `variables`, its `others` (as
  * `SUBST:` and `#REDIRECT`), and the `protocols` an external link may begin with (`https://`,
  * `mailto:`), as the wiki lists them. The words are by the name that MediaWiki has for what they
  * mean, which is the same on every wiki: `if`, `pagename`, `subst`. A function's word is all that
  * a call has before the `:`: `#if` with its `#`, which most functions need, and `lc` without.
  * `switches` are the names of those of the `others` that a page writes as `__NOTOC__`, the ones of
  * extensions with them (`disambiguation`); none when the wiki does not tell them.
  *
  * `wiki.site.markupWords` asks a wiki for its own.
  */
final case class MarkupWords(
    extensionTags: Set[String],
    functions: Map[String, Set[MarkupWords.Word]],
    variables: Map[String, Set[MarkupWords.Word]],
    others: Map[String, Set[MarkupWords.Word]],
    protocols: Vector[String],
    switches: Set[String]
)

object MarkupWords:

  /** A magic word as a page may write it: its `text`, and whether its case matters. */
  final case class Word(text: String, caseSensitive: Boolean):

    private lazy val lowered = text.toLowerCase(Locale.ROOT)

    /** Whether `written` is this word. */
    def matches(written: String): Boolean =
      if caseSensitive then written == text
      else written.toLowerCase(Locale.ROOT) == lowered
