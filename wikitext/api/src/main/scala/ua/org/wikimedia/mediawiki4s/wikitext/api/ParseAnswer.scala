package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.generated.ParseParams.Prop
import ua.org.wikimedia.mediawiki4s.title.{PageTitle, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{
  Anchors,
  Expander,
  OwnRevision,
  PageState,
  Protocols,
  Titles
}
import ua.org.wikimedia.mediawiki4s.wikitext.html.{HtmlRenderer, LooseLinks}

/** Answers `action=parse` (`ApiParse`). */
final private[api] class ParseAnswer(
    wiki: ServedWiki,
    pages: AskedPages,
    expander: Expander,
    renderer: HtmlRenderer
):

  import ParseAnswer.*

  private val titles = Titles.of(wiki.site)
  private val messages = ApiMessages(wiki.site.messages, expander)
  private val links = LooseLinks(wiki.site, wiki.rules.links, wiki.source)
  private val frame = PageFrame(titles, links, messages)
  private val savedForm = SavedForm(expander)

  def of(asked: ParseAsked, now: Instant): Either[ApiFailure, Made] =
    for
      whole <- textOf(asked)
      _ <- refused(asked, whole).toLeft(())
      part <- partOf(whole, asked.section)
      isSaved = asked.isTransformed || asked.isOnlyTransformed
      transformed <- part.sent
        .filter(_ => isSaved)
        .fold(Right(None)): text =>
          savedForm.of(text, part.name, part.title.text.value, now).map(Some(_))
    yield
      val summary = summaryOf(asked, part.title)
      transformed match
        case Some((text, problems)) if asked.isOnlyTransformed =>
          val told = Vector("text" -> Told.Words(text)) ++ ofWikitext(asked, part) ++ summary
          Made(Action, Told.Fields(told), part.warnings, problems)
        case _ =>
          val text = transformed.fold(part.text)((text, _) => text)
          val whenSaved = transformed.fold(Vector.empty)((_, problems) => problems)
          val state = stateOf(asked, part)
          val shown = ShownPage(wiki, renderer, expander, titles, links, frame, part.title, now)
            .of(text, state, asked)
          val after = ofWikitext(asked, part) ++
            transformed
              .filter(_ => asked.props(Prop.Wikitext))
              .map((text, _) => "psttext" -> Told.Words(text))
          val told = top(part, asked) ++ shown.html ++ summary ++ shown.facts ++ after ++
            shown.properties
          Made(Action, Told.Fields(told), part.warnings, whenSaved ++ shown.problems)

  /** What the text is a state of. MediaWiki forgets the revision of a section when it was asked by
    * the page, and not of one that was asked by the revision.
    */
  private def stateOf(asked: ParseAsked, part: Text): PageState =
    val isByPage = !part.isRevision && part.sent.isEmpty
    part.page
      .filter(_ => !isByPage || asked.section.isEmpty)
      .fold(PageState.Unsaved): page =>
        page.state:
          if isByPage then OwnRevision.Newest
          else if part.isRevision && asked.section.isEmpty then OwnRevision.Older
          else OwnRevision.OfSource

  private def top(part: Text, asked: ParseAsked): Vector[(String, Told)] =
    val redirects = part.passed.map: passed =>
      "redirects" -> Told.Rows(
        passed.map: one =>
          val to = Vector("from" -> one.from.value, "to" -> one.to.value) ++
            one.part.map("tofragment" -> _)
          Told.Fields(to.map((name, value) => name -> Told.text(value)))
      )
    val revision = part.page
      .filter(_ => part.isRevision || part.sent.isEmpty && asked.props(Prop.Revid))
      .map("revid" -> _.revision.value)
      .map((name, number) => name -> Told.number(number))
    Vector("title" -> Told.text(part.name.value), "pageid" -> Told.number(part.id)) ++
      revision ++ redirects

  private def ofWikitext(asked: ParseAsked, part: Text): Vector[(String, Told)] =
    Option.when(asked.props(Prop.Wikitext))("wikitext" -> Told.Words(part.text)).toVector

  /** The message with the name of the page that describes a module. */
  private val documentation =
    wiki.site.messages.getOrElse("scribunto-doc-page-name", "Module:$1/doc")

  /** Why `text` is not rendered: it is no wikitext, by what the wiki says or else by its title. */
  private def refused(asked: ParseAsked, text: Text): Option[ApiFailure] =
    val model = asked.of match
      case PageOf.Given(_, _, _, true) => ContentModels.Wikitext
      case _                           =>
        val ofPage = text.page.filter(_ => text.sent.isEmpty).map(_.model)
        ofPage.getOrElse(ContentModels.of(text.title, documentation))
    Option.unless(model == ContentModels.Wikitext):
      Unsupported.failure(Action, "contentmodel", Some(model), Unsupported.OnlyWikitext)

  /** The text that is asked for, whole. */
  private def textOf(asked: ParseAsked): Either[ApiFailure, Text] = asked.of match
    case PageOf.Revised(revision) =>
      pages.revised(Action, revision).map(page => saved(page, None, None).copy(isRevision = true))
    case PageOf.Named(title, follows) =>
      pages.named(Action, title).flatMap(following(_, follows, None))
    case PageOf.Numbered(number, follows) =>
      pages.numbered(Action, number).flatMap(following(_, follows, Some(number)))
    case PageOf.Given(text, title, revision, _) =>
      pages
        .context(Action, title, revision)
        .map: context =>
          val named = pages.parsed(context.title)
          Text(
            named,
            pages.named(named),
            context.saved.orElse(pages.saved(named)).fold(0L)(_.id.value),
            text.getOrElse(""),
            context.saved,
            Some(text.getOrElse("")),
            None,
            context.warning.toVector,
            isRevision = false,
            pages.named(named).value
          )

  private def following(
      page: SavedPage,
      follows: Boolean,
      number: Option[PageId]
  ): Either[ApiFailure, Text] =
    if !follows then Right(saved(page, None, number))
    else pages.followed(Action, page).map((last, passed) => saved(last, Some(passed), number))

  private def saved(page: SavedPage, passed: Option[Vector[Passed]], number: Option[PageId]) =
    Text(
      pages.parsed(page.title),
      page.title,
      number.getOrElse(page.id).value,
      page.text,
      Some(page),
      None,
      passed,
      Vector.empty,
      isRevision = false,
      number.fold(page.title.value)(id => s"page ID ${id.value}")
    )

  private def partOf(text: Text, section: Option[SectionOf]): Either[ApiFailure, Text] =
    section match
      case None                         => Right(text)
      case Some(SectionOf.New(heading)) =>
        val line = heading.filter(_.nonEmpty).fold("")(name => s"== $name ==\n")
        Right(text.withText(line + text.text))
      case Some(SectionOf.Numbered(index)) =>
        PageSections
          .of(text.text, index, wiki.site.syntax)
          .map(text.withText)
          .toRight(
            ApiFailure(
              Action,
              "nosuchsection",
              ApiText("There is no section $1 in $2.", index, text.calledInErrors)
            )
          )

  /** The summary that the edit would have, made of the heading of a new section without one. */
  private def summaryOf(asked: ParseAsked, title: Title): Option[(String, Told)] =
    val heading = asked.section.collect { case SectionOf.New(heading) => heading }
    val isNew = heading.isDefined
    val name = heading.flatten.getOrElse("")
    val written = asked.summary.getOrElse("")
    Option.when(asked.summary.isDefined || heading.flatten.isDefined):
      val text =
        if !isNew || (name.nonEmpty && written.nonEmpty) then written
        else
          val words = if name.nonEmpty then name else written
          if words.isEmpty then ""
          else
            messages.around(
              "newsectionsummary",
              Anchors.withoutMarkup(words, Protocols(wiki.site.syntax.words.protocols))
            )
      "parsedsummary" ->
        Told.Words(links.summary(text, title, isNew, messages.text("autocomment-top")))

private[api] object ParseAnswer:

  private val Action = "parse"

  /** A text of a page. `page` is what the wiki has of it, `sent` is there for a text of the
    * request, `passed` when redirects were to be followed; `id` is the number of the page, 0
    * without one.
    */
  final private case class Text(
      title: Title,
      name: PageTitle,
      id: Long,
      text: String,
      page: Option[SavedPage],
      sent: Option[String],
      passed: Option[Vector[Passed]],
      warnings: Vector[ApiWarning],
      isRevision: Boolean,
      calledInErrors: String
  ):
    def withText(text: String): Text = copy(text = text, sent = sent.map(_ => text))
