package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}

/** What a page tells of itself by `{{DEFAULTSORT:}}` and `{{DISPLAYTITLE:}}`, and what the wiki is
  * called.
  */
private[expand] object PageFacts:

  val ById: Map[String, PlainCall => Result] = Map(
    "defaultsort" -> (call => Result.Text(defaultSort(call))),
    "displaytitle" -> (call => Result.Text(displayTitle(call))),
    "revisionid" -> (call => Result.Text(revisionOf(call)))
  )

  val Variables: Map[String, Run => String] =
    Map(
      "sitename" -> (_.site.general.sitename),
      "contentlanguage" -> (_.site.general.lang),
      "revisionid" -> (run => stub(run, run.page).getOrElse(ownRevision(run)))
    )

  /** The revision of the page that a call names (`CoreParserFunctions::revisionid`). */
  private def revisionOf(call: PlainCall): String =
    val run = call.run
    run.titles
      .read(call.first)
      .filter(title => title.interwiki.isEmpty)
      .fold(""): title =>
        stub(run, title).getOrElse:
          val mayBeThere = title.ns.value >= Namespace.Main.value
          if mayBeThere && (run.pages.isRead(title) || run.mayAsk()) then
            run.pages.revision(title).fold("")(_.value.toString)
          else ""

  /** What stands for the number on a wiki that does not tell the page its own, so that it need not
    * make the page twice when it is saved; talk pages get the number there too.
    */
  private def stub(run: Run, title: Title): Option[String] =
    val isOwn = run.titles.pageTitle(title) == run.titles.pageTitle(run.page)
    val isTalk = title.ns.value > 0 && (title.ns.value & 1) == 1
    Option.when(isOwn && run.site.general.miserMode && !isTalk):
      if ownRevision(run).isEmpty then "" else "-"

  private def ownRevision(run: Run): String =
    run.state match
      case Some(PageState.Saved(revision)) => revision.value.toString
      case Some(PageState.Unsaved)         => ""
      case None => throw Unsupported(Problem.Kind.NoVariable("revisionid"))

  private def defaultSort(call: PlainCall): String =
    if call.first.isEmpty then ""
    else
      val run = call.run
      val old = run.facts.defaultSort
      put(call, "defaultsort", old)(run.facts.copy(defaultSort = Some(call.first)))(
        PhpNumber.looselyEqual(_, call.first)
      )

  /** Puts `facts` in, unless the call says that what is there stays; gives the notice for a value
    * `old` that was there and is not the `same`.
    */
  private def put(call: PlainCall, name: String, old: Option[String])(facts: => Run.Facts)(
      isSame: String => Boolean
  ): String =
    def says(word: String) = call.run.site.syntax.isWord(s"${name}_$word", call(1))
    val stays = says("noreplace")
    if old.isEmpty || !stays then call.run.facts = facts
    old match
      case Some(before) if !stays && !says("noerror") && !isSame(before) =>
        val texts = Vector(before, call.first).map(text => call.run.escaped(Marks.removed(text)))
        Marks.errorSpan(call.run.notice(s"duplicate-$name", texts*))
      case _ => ""

  /** The page's title in the form that the page gives it, when it is still its own. */
  private def displayTitle(call: PlainCall): String =
    val run = call.run
    val text = Marks.removed(call.first)
    if HasMarkup.findFirstIn(text).isDefined then
      throw Unsupported(Problem.Kind.NoFunction("displaytitle"))
    if run.titles.read(text).contains(run.page) then
      put(call, "displaytitle", run.facts.displayTitle)(run.facts.copy(displayTitle = Some(text)))(
        _ == text
      )
    else ""

  /** What is read before the title is compared, which is not done here. */
  private val HasMarkup = "''|[<>&]".r
