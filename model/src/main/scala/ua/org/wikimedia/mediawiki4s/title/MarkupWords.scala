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

  /** The words from what a wiki lists of itself (`meta=siteinfo`): its tags (`<ref>`), functions,
    * variables, protocols and switches by their names, and its magic words. A function or a
    * variable is every alias of the magic word of its name, a function's with the `#` that a call
    * needs and without a closing colon, or, when there is no such magic word, its name in any case.
    */
  private[mediawiki4s] def listed(
      extensionTags: Vector[String],
      functions: Vector[String],
      variables: Vector[String],
      protocols: Vector[String],
      switches: Vector[String],
      magicWords: Map[String, Vector[Word]]
  ): MarkupWords =
    MarkupWords(
      extensionTags =
        extensionTags.map(_.stripPrefix("<").stripSuffix(">").toLowerCase(Locale.ROOT)).toSet,
      functions = functions.map(name => name -> functionWords(magicWords, name).toSet).toMap,
      variables = variables.map(name => name -> wordsOf(magicWords, name).toSet).toMap,
      others = (magicWords -- functions -- variables).view.mapValues(_.toSet).toMap,
      protocols = protocols,
      switches = switches.toSet
    )

  private type MagicWords = Map[String, Vector[Word]]

  private def wordsOf(magicWords: MagicWords, name: String): Vector[Word] =
    magicWords.getOrElse(name, Vector(Word(name, caseSensitive = false)))

  /** The words of the function `name` as `Parser::setFunctionHook` registers them. */
  private def functionWords(magicWords: MagicWords, name: String): Vector[Word] =
    for
      word <- wordsOf(magicWords, name)
      called = word.text.stripSuffix(":").stripSuffix("\uff1a")
      text <-
        if called.startsWith("#") || FunctionsWithoutHash(name) then Vector(called)
        else if FunctionsWithHash(name) then Vector(s"#$called")
        else Vector(s"#$called", called)
    yield word.copy(text = text)

  /** The functions that a page calls without a `#`, by their names in `functionhooks`. No wiki
    * tells them, so this list and the next one are kept by hand: what ten of Wikimedia's wikis
    * answered on 2026-12-26, and eleven on 2026-12-30, when every word was called in both ways.
    * `MarkupWordsIntegrationSpec` asks two of them again. `pagesinnamespace` is from
    * `CoreParserFunctions` of 1.47, since Wikimedia has it switched off.
    */
  private val FunctionsWithoutHash: Set[String] =
    """anchorencode basepagename basepagenamee bidi canonicalurl canonicalurle cascadingsources
      |categorysort defaultsort displaytitle filepath formatnum fullpagename fullpagenamee
      |fullurl fullurle gender grammar int lc lcfirst localurl localurle namespace namespacee
      |namespacenumber noexternallanglinks ns nse numberingroup numberofactiveusers
      |numberofadmins numberofarticles numberofedits numberoffiles numberofpages numberofusers
      |PAGEBANNER padleft padright pageid pagename pagenamee pagesincategory pagesinnamespace pagesize pendingchangelevel
      |plural protectionexpiry protectionlevel revisionday revisionday2 revisionid
      |revisionmonth revisionmonth1 revisiontimestamp revisionuser revisionyear rootpagename
      |rootpagenamee shortdesc subjectpagename subjectpagenamee subjectspace subjectspacee
      |subpagename subpagenamee talkpagename talkpagenamee talkspace talkspacee uc ucfirst
      |urlencode""".stripMargin.split("\\s+").toSet

  /** Those that need the `#`. */
  private val FunctionsWithHash: Set[String] =
    """assessment babel bcp47 calendar categorytree chart commaSeparatedList contentmodel
      |coordinates dd2dms deg2dd dir expr formal formatdate geoLink if ifeq iferror ifexist ifexpr
      |insider interlanguagelink interwikilink invoke isbn isin language lqtpagelimit lst lsth lstx
      |mentor property rel2abs related special speciale statements switch tag target time timef timefl
      |timel titleparts translation uic useliquidthreads""".stripMargin.split("\\s+").toSet
