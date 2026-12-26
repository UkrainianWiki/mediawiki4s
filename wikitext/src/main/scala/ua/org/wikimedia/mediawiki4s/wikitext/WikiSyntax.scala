package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.title.{MarkupWords, TitleCodec}

/** What a wiki decides about how its wikitext reads: the names of its pages and namespaces
  * (`titles`) and the words of its markup (`words`).
  */
final class WikiSyntax private (val titles: TitleCodec, val words: MarkupWords):

  /** What begins an address and no page's name, in lower case. */
  private[wikitext] val protocols: Vector[String] = words.protocols.map(Stretch.lowerCase)

  /** Whether `written` is the word of a parser function, or of a variable. */
  private[wikitext] val isFunction: String => Boolean = WikiSyntax.anyOf(words.functions)
  private[wikitext] val isVariable: String => Boolean = WikiSyntax.anyOf(words.variables)

object WikiSyntax:

  /** Tells whether a text is one of `words`, without looking at each of them. */
  private def anyOf(words: Set[MarkupWords.Word]): String => Boolean =
    val (sensitive, others) = words.partition(_.caseSensitive)
    val exact = sensitive.map(_.text)
    val lowerCase = others.map(word => word.text.toLowerCase(Locale.ROOT))
    written => exact(written) || lowerCase(written.toLowerCase(Locale.ROOT))

  /** The syntax of a wiki, from its own words (`wiki.site.markupWords`) and titles
    * (`wiki.site.titleCodec`).
    */
  def of(titles: TitleCodec, words: MarkupWords): WikiSyntax = new WikiSyntax(titles, words)

  /** The syntax of Wikimedia's wikis without asking one, with the wiki's own `titles`: the
    * extension tags that any of ten wikis listed on 2026-12-26 (the English and Ukrainian
    * Wikipedia, Commons, the Ukrainian Wikisource, the English Wiktionary and Wikinews, Wikidata,
    * the German Wikivoyage, Wikimedia Ukraine's wiki and mediawiki.org), and the functions,
    * variables and protocols that `en.wikipedia.org` listed that day (`siprop=functionhooks`,
    * `variables`, `protocols` and `magicwords`), the functions without a closing colon. As the wiki
    * gives them, a function's word has its `#` only where the wiki's own word does (`#FORMAL`, but
    * `if`). A wiki's words of its own language are not among them: ask the wiki and use [[of]].
    */
  def wikimedia(titles: TitleCodec): WikiSyntax = of(titles, WikimediaWords)

  /** The extension tags whose content is wikitext. No wiki tells which they are, so this list is
    * kept by hand. `abschnitt` is the German name of `section`.
    */
  private[wikitext] val WikitextTags: Set[String] =
    Set("ref", "references", "poem", "indicator", "section", "abschnitt")

  private def split(words: String): Vector[String] = words.stripMargin.split("\\s+").toVector

  private def magic(sensitive: String, insensitive: String): Set[MarkupWords.Word] =
    (split(sensitive).map(MarkupWords.Word(_, caseSensitive = true)) ++
      split(insensitive).map(MarkupWords.Word(_, caseSensitive = false))).toSet

  private val Tags =
    """pre nowiki gallery indicator langconvert ref references poem section
      |math chem ce score timeline templatedata mapframe maplink graph hiero inputbox
      |syntaxhighlight source templatestyles imagemap categorytree pagelist pages pagequality
      |phonos abschnitt article-guidance charinsert dynamicpagelist languages page-collection quiz
      |rss"""

  private val CaseSensitiveFunctions =
    """#bcp47 #contentmodel #dir #FORMAL #interlanguagelink #interwikilink #isbn ARTICLEPAGENAME
      |ARTICLEPAGENAMEE ARTICLESPACE ARTICLESPACEE BASEPAGENAME BASEPAGENAMEE CASCADINGSOURCES
      |CATEGORYSORT DEFAULTCATEGORYSORT DEFAULTSORT DEFAULTSORTKEY DISPLAYTITLE FULLPAGENAME
      |FULLPAGENAMEE NAMESPACE NAMESPACEE NAMESPACENUMBER NUMBERINGROUP NUMBEROFACTIVEUSERS
      |NUMBEROFADMINS NUMBEROFARTICLES NUMBEROFEDITS NUMBEROFFILES NUMBEROFPAGES NUMBEROFUSERS
      |NUMINGROUP PAGENAME PAGENAMEE PAGESINCAT PAGESINCATEGORY PAGESIZE PROTECTIONEXPIRY
      |PROTECTIONLEVEL REVISIONDAY REVISIONDAY2 REVISIONID REVISIONMONTH REVISIONMONTH1
      |REVISIONTIMESTAMP REVISIONUSER REVISIONYEAR ROOTPAGENAME ROOTPAGENAMEE SHORTDESC
      |SUBJECTPAGENAME SUBJECTPAGENAMEE SUBJECTSPACE SUBJECTSPACEE SUBPAGENAME SUBPAGENAMEE
      |TALKPAGENAME TALKPAGENAMEE TALKSPACE TALKSPACEE timef timefl"""

  private val AnyCaseFunctions =
    """#LANGUAGE ANCHORENCODE assessment babel BIDI CANONICALURL CANONICALURLE categorytree chart
      |commaseparatedlist coordinates dateformat expr FILEPATH formatdate FORMATNUM FULLURL FULLURLE
      |GENDER GRAMMAR if ifeq iferror ifexist ifexpr INT invoke LC LCFIRST LOCALURL LOCALURLE lst
      |lsth lstx mentor noexternallanglinks NS NSE PADLEFT PADRIGHT PAGEID pendingchangelevel PLURAL
      |property rel2abs related section section-h section-x special speciale statements switch tag
      |target time timel titleparts UC UCFIRST uic URLENCODE userinfocard"""

  private val CaseSensitiveVariables =
    """! #bcp47 #contentmodel #dir = ARTICLEPAGENAME ARTICLEPAGENAMEE ARTICLESPACE ARTICLESPACEE
      |BASEPAGENAME BASEPAGENAMEE CASCADINGSOURCES CONTENTLANG CONTENTLANGUAGE CURRENTDAY CURRENTDAY2
      |CURRENTDAYNAME CURRENTDOW CURRENTHOUR CURRENTMONTH CURRENTMONTH1 CURRENTMONTH2
      |CURRENTMONTHABBREV CURRENTMONTHNAME CURRENTMONTHNAMEGEN CURRENTTIME CURRENTTIMESTAMP
      |CURRENTVERSION CURRENTWEEK CURRENTYEAR DIRECTIONMARK DIRMARK FULLPAGENAME FULLPAGENAMEE
      |LOCALDAY LOCALDAY2 LOCALDAYNAME LOCALDOW LOCALHOUR LOCALMONTH LOCALMONTH1 LOCALMONTH2
      |LOCALMONTHABBREV LOCALMONTHNAME LOCALMONTHNAMEGEN LOCALTIME LOCALTIMESTAMP LOCALWEEK LOCALYEAR
      |NAMESPACE NAMESPACEE NAMESPACENUMBER NUMBEROFACTIVEUSERS NUMBEROFADMINS NUMBEROFARTICLES
      |NUMBEROFEDITS NUMBEROFFILES NUMBEROFPAGES NUMBEROFUSERS PAGELANGUAGE PAGENAME PAGENAMEE
      |REVISIONDAY REVISIONDAY2 REVISIONID REVISIONMONTH REVISIONMONTH1 REVISIONSIZE
      |REVISIONTIMESTAMP REVISIONUSER REVISIONYEAR ROOTPAGENAME ROOTPAGENAMEE SITENAME
      |SUBJECTPAGENAME SUBJECTPAGENAMEE SUBJECTSPACE SUBJECTSPACEE SUBPAGENAME SUBPAGENAMEE
      |TALKPAGENAME TALKPAGENAMEE TALKSPACE TALKSPACEE USERLANGUAGE"""

  private val AnyCaseVariables =
    """#LANGUAGE ARTICLEPATH noexternallanglinks numberofwikis PAGEID pendingchangelevel SCRIPTPATH
      |SERVER SERVERNAME STYLEPATH wbreponame"""

  private val Protocols =
    """// bitcoin: ftp:// ftps:// geo: git:// gopher:// http:// https:// irc:// ircs:// magnet:
      |mailto: matrix: mms:// news: nntp:// redis:// sftp:// sip: sips: sms: ssh:// svn:// tel:
      |telnet:// urn: wikipedia:// worldwind:// xmpp:"""

  // Last, so that the lists above are there when it is built.
  private val WikimediaWords: MarkupWords = MarkupWords(
    extensionTags = split(Tags).toSet,
    functions = magic(CaseSensitiveFunctions, AnyCaseFunctions),
    variables = magic(CaseSensitiveVariables, AnyCaseVariables),
    protocols = split(Protocols)
  )
