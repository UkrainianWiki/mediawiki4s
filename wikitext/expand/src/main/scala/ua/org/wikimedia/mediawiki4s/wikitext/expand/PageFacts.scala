package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.Quotes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.TitleTags

/** What a page tells of itself by `{{DEFAULTSORT:}}` and `{{DISPLAYTITLE:}}`, the size of a page,
  * and what the wiki is called.
  */
private[expand] object PageFacts:

  /** The argument behind the first two. */
  private val Second = 2

  val ById: Map[String, PlainCall => Result] = Map(
    "defaultsort" -> (call => Result.Text(defaultSort(call))),
    "displaytitle" -> (call => Result.Text(displayTitle(call))),
    "revisionid" -> (call => Result.Text(revisionOf(call))),
    "pagesize" -> (call => Result.Text(sizeOf(call))),
    "pagesincategory" -> categorySize
  )

  val Variables: Map[String, Run => String] =
    Map(
      "sitename" -> (_.site.general.sitename),
      "contentlanguage" -> (_.site.general.lang),
      "revisionid" -> (run => stub(run, run.page).getOrElse(ownRevision(run))),
      "revisionsize" -> (_.size.toString)
    )

  /** The bytes of the page that a call names, 0 for what is no page of the wiki and for a question
    * too many (`CoreParserFunctions::pagesize`).
    */
  private def sizeOf(call: PlainCall): String =
    val run = call.run
    val size = run.titles
      .read(call.first)
      .filter(title => title.interwiki.isEmpty)
      .fold(0L): title =>
        def mayAsk = run.pages.isRead(title) || run.mayAsk()
        own(run, title) match
          case OwnRevision.Newest             => run.size
          case OwnRevision.Older if mayAsk    => run.pages.sized(title, run.size)
          case OwnRevision.OfSource if mayAsk => run.pages.size(title)
          case _                              => 0L
      .toString
    if run.site.syntax.isWord("rawsuffix", call(1)) then size else run.numbers.written(size)

  /** How many pages the category that a call names has (`CoreParserFunctions::pagesincategory`): 0
    * for what is no title. The word for a plain number may stand before or after the kind of pages;
    * any other word is for all of them.
    */
  private def categorySize(call: PlainCall): Result =
    val run = call.run
    def isWord(id: String, text: String) = run.site.syntax.isWord(id, text)
    val (kind, form) =
      if isWord("rawsuffix", call(1)) then (call(Second), call(1)) else (call(1), call(Second))
    val size = run.titles.inNamespace(Namespace.Category, call.first) match
      case Some(title) => run.categorySize(title)
      case None        => CategorySize.Empty
    val number =
      if isWord("pagesincategory_all", kind) then size.all
      else if isWord("pagesincategory_pages", kind) then size.pages
      else if isWord("pagesincategory_subcats", kind) then size.subcategories
      else if isWord("pagesincategory_files", kind) then size.files
      else size.all
    NumberFunctions.shown(call, number, form)

  /** The revision of the page that a call names (`CoreParserFunctions::revisionid`). */
  private def revisionOf(call: PlainCall): String =
    val run = call.run
    run.titles
      .read(call.first)
      .filter(title => title.interwiki.isEmpty)
      .fold(""): title =>
        stub(run, title).getOrElse:
          def mayAsk = title.ns.value >= Namespace.Main.value &&
            (run.pages.isRead(title) || run.mayAsk())
          own(run, title) match
            case OwnRevision.Newest          => ownRevision(run)
            case OwnRevision.Older if mayAsk =>
              run.pages.sized(title, run.size): Unit
              ownRevision(run)
            case OwnRevision.OfSource if mayAsk =>
              run.pages.revision(title).fold("")(_.value.toString)
            case _ => ""

  /** What stands for the number on a wiki that does not tell the page its own, so that it need not
    * make the page twice when it is saved; talk pages get the number there too.
    */
  private def stub(run: Run, title: Title): Option[String] =
    val isTalk = title.ns.value > 0 && (title.ns.value & 1) == 1
    Option.when(run.isOfPage(title) && run.site.general.miserMode && !isTalk):
      if ownRevision(run).isEmpty then "" else "-"

  /** What `title` is asked about by: another page is always one of the source. */
  private def own(run: Run, title: Title): OwnRevision =
    run.state match
      case Some(saved: PageState.Saved) if run.isOfPage(title) => saved.own
      case _                                                   => OwnRevision.OfSource

  private def ownRevision(run: Run): String =
    run.state match
      case Some(saved: PageState.Saved) => saved.revision.value.toString
      case Some(PageState.Unsaved)      => ""
      case None                         => throw Unsupported(Problem.Kind.NoVariable("revisionid"))

  private def defaultSort(call: PlainCall): String =
    if call.first.isEmpty then ""
    else
      val run = call.run
      val old = run.facts.defaultSort
      put(call, "defaultsort", old, call.first)(run.facts.copy(defaultSort = Some(call.first)))(
        PhpNumber.looselyEqual(_, call.first)
      )

  /** Puts `facts` in, unless the call says that what is there stays; gives the notice for a value
    * `old` that was there and is not the `same`, in which the new one is `shown`.
    */
  private def put(call: PlainCall, name: String, old: Option[String], shown: String)(
      facts: => Run.Facts
  )(isSame: String => Boolean): String =
    def says(word: String) = call.run.site.syntax.isWord(s"${name}_$word", call(1))
    val stays = says("noreplace")
    if old.isEmpty || !stays then call.run.facts = facts
    old match
      case Some(before) if !stays && !says("noerror") && !isSame(before) =>
        val texts = Vector(before, shown).map(text => call.run.escaped(Marks.removed(text)))
        Marks.errorSpan(call.run.notice(s"duplicate-$name", texts*))
      case _ => ""

  /** The page's title in the form that the page gives it, when it is still its own. */
  private def displayTitle(call: PlainCall): String =
    val run = call.run
    run.titleTags
      .filtered(Marks.removed(Quotes.html(call.first)))
      .filter(title => run.titles.read(TitleTags.plain(title.html)).exists(isPage(run, _)))
      .fold(""): title =>
        val html = title.html
        if !title.isWhole then run.note(Problem.Kind.OverLimit("formatting"))
        put(call, "displaytitle", run.facts.displayTitle, TitleTags.shown(html))(
          run.facts.copy(displayTitle = Some(html))
        )(_ == html)

  /** Whether `title` is the page's own, with no part of it named. */
  private def isPage(run: Run, title: Title): Boolean =
    title.fragment.forall(_.isEmpty) && title.copy(fragment = None) == run.page
