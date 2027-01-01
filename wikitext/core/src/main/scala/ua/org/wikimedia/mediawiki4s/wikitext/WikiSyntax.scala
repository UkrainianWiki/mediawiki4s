package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.title.{MarkupWords, TitleCodec}

/** What a wiki decides about how its wikitext reads: the names of its pages and namespaces
  * (`titles`) and the words of its markup (`words`).
  */
final class WikiSyntax private (val titles: TitleCodec, val words: MarkupWords):

  /** What begins an address and no page's name, in lower case. */
  private[wikitext] val protocols: Vector[String] = words.protocols.map(Stretch.lowerCase)

  /** Finds where a link to the web begins. */
  private[wikitext] lazy val webAddresses: Pattern = WebLinkReader.pattern(protocols)

  /** The id of the parser function that `written`, all that stands before the colon, calls. */
  private[wikitext] val functionId: String => Option[String] = WikiSyntax.idBy(words.functions)

  /** The id of the variable that `written` names. */
  private[wikitext] val variableId: String => Option[String] = WikiSyntax.idBy(words.variables)

  /** Whether `written` is one of the words of `id`, one of the wiki's `others`. */
  private[wikitext] def isWord(id: String, written: String): Boolean =
    other(id).exists(_.matches(written))

  private val lastSwitches = AtomicReference(SwitchWords(words, Set.empty))

  /** Finds the switches of the names `ids`. The last are kept, as one reads many pages for the
    * same.
    */
  private[wikitext] def switches(ids: Set[String]): SwitchWords =
    val last = lastSwitches.get
    if last.ids == ids then last
    else
      val made = SwitchWords(words, ids)
      lastSwitches.set(made)
      made

  /** What follows the word of `id` that `text` begins with, the longest of them. */
  private[wikitext] def afterWord(id: String, text: String): Option[String] =
    other(id)
      .filter: word =>
        text.regionMatches(!word.caseSensitive, 0, word.text, 0, word.text.length)
      .map(_.text.length)
      .maxOption
      .map(text.substring)

  /** What stands in `text` for the `$1` of a word of `id`, as `100` in `100px`. */
  private[wikitext] def insideWord(id: String, text: String): Option[String] =
    other(id).iterator
      .filter(_.text.contains(WikiSyntax.Value))
      .flatMap: word =>
        val place = word.text.indexOf(WikiSyntax.Value)
        val (before, after) =
          (word.text.substring(0, place), word.text.substring(place + WikiSyntax.Value.length))
        val end = text.length - after.length
        def has(part: String, at: Int) =
          text.regionMatches(!word.caseSensitive, at, part, 0, part.length)
        Option.when(end >= before.length && has(before, 0) && has(after, end)):
          text.substring(before.length, end)
      .nextOption()

  /** The English words are the wiki's own too, so they stand for those that it has not told. */
  private def other(id: String): Set[MarkupWords.Word] =
    words.others.getOrElse(id, WikiSyntax.WikimediaWords.others.getOrElse(id, Set.empty))

object WikiSyntax:

  /** Stands in a word for what a page writes there. */
  private val Value = "$1"

  /** Tells which of `words` a text is, without looking at each of them: first a word whose case
    * matters, as `Parser::callParserFunction` does.
    */
  private def idBy(words: Map[String, Set[MarkupWords.Word]]): String => Option[String] =
    val ids = for
      (id, ofId) <- words.toVector.sortBy((id, _) => id)
      word <- ofId
    yield word -> id
    val (sensitive, others) = ids.partition((word, _) => word.caseSensitive)
    val exact = sensitive.map((word, id) => word.text -> id).toMap
    val lowerCase = others.map((word, id) => word.text.toLowerCase(Locale.ROOT) -> id).toMap
    written => exact.get(written).orElse(lowerCase.get(written.toLowerCase(Locale.ROOT)))

  /** The syntax of a wiki, from its own words (`wiki.site.markupWords`) and titles
    * (`wiki.site.titleCodec`).
    */
  def of(titles: TitleCodec, words: MarkupWords): WikiSyntax = new WikiSyntax(titles, words)

  /** The syntax of Wikimedia's wikis without asking one, with the wiki's own `titles`: the
    * extension tags that any of ten wikis listed on 2026-12-26 (the English and Ukrainian
    * Wikipedia, Commons, the Ukrainian Wikisource, the English Wiktionary and Wikinews, Wikidata,
    * the German Wikivoyage, Wikimedia Ukraine's wiki and mediawiki.org), and the functions,
    * variables and protocols that `en.wikipedia.org` listed that day (`siprop=functionhooks`,
    * `variables`, `protocols` and `magicwords`), the functions as a call has them (`#if`, `lc`). A
    * wiki's words of its own language are not among them: ask the wiki and use [[of]].
    */
  def wikimedia(titles: TitleCodec): WikiSyntax = of(titles, WikimediaWords)

  /** The extension tags whose content is wikitext. No wiki tells which they are, so this list is
    * kept by hand. `abschnitt` is the German name of `section`.
    */
  private[wikitext] val WikitextTags: Set[String] =
    Set("ref", "references", "poem", "indicator", "section", "abschnitt")

  private def split(words: String): Vector[String] = words.stripMargin.split("\\s+").toVector

  /** The words of a list by their ids: `id=WORD,WORD`, or `WORD` alone for one whose id is the word
    * in lower case without its `#`.
    */
  private def magic(sensitive: String, insensitive: String): Map[String, Set[MarkupWords.Word]] =
    def read(words: String, caseSensitive: Boolean) = split(words).map:
      case Listed(id, texts) =>
        id -> texts.split(',').map(MarkupWords.Word(_, caseSensitive)).toSet
      case word => idOf(word) -> Set(MarkupWords.Word(word, caseSensitive))
    (read(sensitive, caseSensitive = true) ++ read(insensitive, caseSensitive = false)).toMap

  private val Listed = "([^=]+)=(.+)".r

  private def idOf(word: String): String = word.stripPrefix("#").toLowerCase(Locale.ROOT)

  private val Tags =
    """pre nowiki gallery indicator langconvert ref references poem section
      |math chem ce score timeline templatedata mapframe maplink graph hiero inputbox
      |syntaxhighlight source templatestyles imagemap categorytree pagelist pages pagequality
      |phonos abschnitt article-guidance charinsert dynamicpagelist languages page-collection quiz
      |rss"""

  private val CaseSensitiveFunctions =
    """BASEPAGENAME BASEPAGENAMEE #bcp47 CASCADINGSOURCES CATEGORYSORT #contentmodel
      |defaultsort=DEFAULTSORT,DEFAULTSORTKEY,DEFAULTCATEGORYSORT #dir DISPLAYTITLE #FORMAL
      |FULLPAGENAME FULLPAGENAMEE #interlanguagelink #interwikilink #isbn NAMESPACE NAMESPACEE
      |NAMESPACENUMBER numberingroup=NUMBERINGROUP,NUMINGROUP NUMBEROFACTIVEUSERS
      |NUMBEROFADMINS NUMBEROFARTICLES NUMBEROFEDITS NUMBEROFFILES NUMBEROFPAGES NUMBEROFUSERS
      |PAGENAME PAGENAMEE pagesincategory=PAGESINCATEGORY,PAGESINCAT PAGESIZE PROTECTIONEXPIRY
      |PROTECTIONLEVEL REVISIONDAY REVISIONDAY2 REVISIONID REVISIONMONTH REVISIONMONTH1
      |REVISIONTIMESTAMP REVISIONUSER REVISIONYEAR ROOTPAGENAME ROOTPAGENAMEE SHORTDESC
      |subjectpagename=SUBJECTPAGENAME,ARTICLEPAGENAME
      |subjectpagenamee=SUBJECTPAGENAMEE,ARTICLEPAGENAMEE
      |subjectspace=SUBJECTSPACE,ARTICLESPACE subjectspacee=SUBJECTSPACEE,ARTICLESPACEE
      |SUBPAGENAME SUBPAGENAMEE TALKPAGENAME TALKPAGENAMEE TALKSPACE TALKSPACEE #timef #timefl"""

  private val AnyCaseFunctions =
    """ANCHORENCODE #assessment #babel BIDI CANONICALURL CANONICALURLE #categorytree #chart
      |commaSeparatedList=#commaseparatedlist #coordinates #expr FILEPATH
      |formatdate=#formatdate,#dateformat FORMATNUM FULLURL FULLURLE GENDER GRAMMAR #if #ifeq
      |#iferror #ifexist #ifexpr INT #invoke #LANGUAGE LC LCFIRST LOCALURL LOCALURLE
      |lst=#lst,#section lsth=#lsth,#section-h lstx=#lstx,#section-x #mentor
      |noexternallanglinks NS NSE PADLEFT PADRIGHT PAGEID pendingchangelevel PLURAL #property
      |#rel2abs #related #special #speciale #statements #switch #tag #target #time #timel
      |#titleparts UC UCFIRST uic=#uic,#userinfocard URLENCODE"""

  private val CaseSensitiveVariables =
    """! = BASEPAGENAME BASEPAGENAMEE #bcp47 CASCADINGSOURCES
      |contentlanguage=CONTENTLANGUAGE,CONTENTLANG #contentmodel CURRENTDAY CURRENTDAY2
      |CURRENTDAYNAME CURRENTDOW CURRENTHOUR currentmonth=CURRENTMONTH,CURRENTMONTH2
      |CURRENTMONTH1 CURRENTMONTHABBREV CURRENTMONTHNAME CURRENTMONTHNAMEGEN CURRENTTIME
      |CURRENTTIMESTAMP CURRENTVERSION CURRENTWEEK CURRENTYEAR #dir
      |directionmark=DIRECTIONMARK,DIRMARK FULLPAGENAME FULLPAGENAMEE LOCALDAY LOCALDAY2
      |LOCALDAYNAME LOCALDOW LOCALHOUR localmonth=LOCALMONTH,LOCALMONTH2 LOCALMONTH1
      |LOCALMONTHABBREV LOCALMONTHNAME LOCALMONTHNAMEGEN LOCALTIME LOCALTIMESTAMP LOCALWEEK
      |LOCALYEAR NAMESPACE NAMESPACEE NAMESPACENUMBER NUMBEROFACTIVEUSERS NUMBEROFADMINS
      |NUMBEROFARTICLES NUMBEROFEDITS NUMBEROFFILES NUMBEROFPAGES NUMBEROFUSERS PAGELANGUAGE
      |PAGENAME PAGENAMEE REVISIONDAY REVISIONDAY2 REVISIONID REVISIONMONTH REVISIONMONTH1
      |REVISIONSIZE REVISIONTIMESTAMP REVISIONUSER REVISIONYEAR ROOTPAGENAME ROOTPAGENAMEE
      |SITENAME subjectpagename=SUBJECTPAGENAME,ARTICLEPAGENAME
      |subjectpagenamee=SUBJECTPAGENAMEE,ARTICLEPAGENAMEE
      |subjectspace=SUBJECTSPACE,ARTICLESPACE subjectspacee=SUBJECTSPACEE,ARTICLESPACEE
      |SUBPAGENAME SUBPAGENAMEE TALKPAGENAME TALKPAGENAMEE TALKSPACE TALKSPACEE USERLANGUAGE"""

  private val AnyCaseVariables =
    """ARTICLEPATH #LANGUAGE noexternallanglinks numberofwikis PAGEID pendingchangelevel
      |SCRIPTPATH SERVER SERVERNAME STYLEPATH wbreponame"""

  /** Of the other magic words those that decide how a call reads. */
  private val CaseSensitiveOthers =
    "rawsuffix=R timef-time=time timef-date=date timef-both=both timef-pretty=pretty"

  private val AnyCaseOthers =
    """default=#default defaultsort_noerror=noerror defaultsort_noreplace=noreplace
      |displaytitle_noerror=noerror displaytitle_noreplace=noreplace msg=MSG: msgnw=MSGNW:
      |nocommafysuffix=NOSEP raw=RAW: redirect=#REDIRECT safesubst=SAFESUBST: subst=SUBST:
      |url_path=PATH url_query=QUERY url_wiki=WIKI"""

  private val Protocols =
    """// bitcoin: ftp:// ftps:// geo: git:// gopher:// http:// https:// irc:// ircs:// magnet:
      |mailto: matrix: mms:// news: nntp:// redis:// sftp:// sip: sips: sms: ssh:// svn:// tel:
      |telnet:// urn: wikipedia:// worldwind:// xmpp:"""

  // Last, so that the lists above are there when it is built.
  private val WikimediaWords: MarkupWords = MarkupWords(
    extensionTags = split(Tags).toSet,
    functions = magic(CaseSensitiveFunctions, AnyCaseFunctions),
    variables = magic(CaseSensitiveVariables, AnyCaseVariables),
    others = magic(CaseSensitiveOthers, AnyCaseOthers),
    protocols = split(Protocols),
    switches = Set.empty
  )
