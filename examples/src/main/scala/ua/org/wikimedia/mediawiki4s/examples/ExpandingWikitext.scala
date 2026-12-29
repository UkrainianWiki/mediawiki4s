package ua.org.wikimedia.mediawiki4s.examples

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExpansionSite, PageSource}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageRules

/** The README's snippets of expanding a page's templates, running its Lua modules, making its HTML
  * and answering as MediaWiki's API. Compiled, never run.
  */
object ExpandingWikitext:

  def categories(): Unit =
    import java.time.{Instant, ZoneId}
    import scala.collection.concurrent.TrieMap
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.modules.generated.{AllMessagesParams, QueryParams}
    import ua.org.wikimedia.mediawiki4s.query.PageResult
    import ua.org.wikimedia.mediawiki4s.title.PageTitle
    import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax
    import ua.org.wikimedia.mediawiki4s.wikitext.expand.*

    val wiki = Wiki("commons.wikimedia.org")
    val templates = new PageSource:
      private val kept = TrieMap.empty[PageTitle, PageAnswer]
      private def ask(title: PageTitle): PageAnswer =
        wiki.pages.texts(Vector(title)).all.headOption match
          case Some(PageResult.Found(_, _, _, page, _)) =>
            PageAnswer.Found(page.content, Some(page.revId))
          case _ => PageAnswer.Missing
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        titles.map(title => title -> kept.getOrElseUpdate(title, ask(title))).toMap
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = wiki.pages.exists(titles)

    val syntax = WikiSyntax.of(wiki.site.titleCodec, wiki.site.markupWords)
    val messages = ExpansionSite.MessageKeys
      .grouped(50)
      .flatMap: keys =>
        val asked = QueryParams().meta("allmessages").toParams ++
          AllMessagesParams().messages(keys*).toParams
        val answer = wiki.request(QueryParams.meta.request(asked)).body
        for
          message <- answer("query")("allmessages").arr
          text <- message.obj.get("content")
        yield message("name").str -> text.str
    val info = wiki.site.info
    val site = ExpansionSite(
      info.general,
      syntax,
      messages.toMap,
      ZoneId.of("UTC"),
      Some(info.interwikiMap)
    )
    val expander = Expander(site, templates)

    val title = PageTitle("File:Example.jpg")
    val text = wiki.pages.text(title).fold("")(_.content)
    val page = expander.expand(title, text, Instant.now())
    println(page.categories.map(_.name)) // those that templates add too
    println(page.problems.map(_.kind)) // what could not be expanded, as NoFunction(invoke)

  def withModules(
      site: ExpansionSite,
      templates: PageSource,
      title: PageTitle,
      text: String
  ): Unit =
    import java.time.Instant
    import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Expander, Limits}
    import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

    val withLua = Expander(site, templates, Limits.Default, LuaModules())
    val whole = withLua.expand(title, text, Instant.now())
    println(whole.problems.map(_.kind)) // as NoLuaLibrary(mw.wikibase)

  def html(
      wiki: Wiki[Identity],
      site: ExpansionSite,
      templates: PageSource,
      title: PageTitle
  ): Unit =
    import java.time.Instant
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.id.PageId
    import ua.org.wikimedia.mediawiki4s.modules.Info
    import ua.org.wikimedia.mediawiki4s.query.PageResult
    import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle, TitleText}
    import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
    import ua.org.wikimedia.mediawiki4s.wikitext.html.{
      HtmlRenderer,
      PageRules,
      ReferenceRules,
      StyleRules
    }
    import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

    val commons = Wiki("commons.wikimedia.org") // has the tables that modules read
    val pages = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = templates.pages(titles)
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = templates.exist(titles)
      override def ids(titles: Vector[PageTitle]): Map[PageTitle, PageId] = templates.ids(titles)
      override def filesExist(names: Vector[FileName]): Map[FileName, Boolean] =
        templates.filesExist(names)
      override def files(names: Vector[FileName]): Map[FileName, FileAnswer] =
        templates.files(names)
      override def data(titles: Vector[TitleText]): Map[TitleText, PageAnswer] =
        titles
          .map: title =>
            val table = commons.pages.text(PageTitle(s"Data:$title"))
            title -> table.fold(PageAnswer.Missing)(page =>
              PageAnswer.Found(page.content, Some(page.revId))
            )
          .toMap
      override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
        val answers = for
          batch <- wiki.query.titles(titles).prop(Info()).batches.all
          known = batch.pages.collect {
            case PageResult.Found(_, _, title, page, _) =>
              title -> (if page.info.redirect then LinkedPage.Redirect else LinkedPage.Page)
            case PageResult.Missing(Some(title), _) => title -> LinkedPage.Missing
          }.toMap
          title <- titles // the wiki may write it otherwise in its answer
          page <- known.get(batch.titles.resolve(title))
        yield title -> page
        answers.toMap

    val limits = Limits.Default
    val rules = PageRules(
      wiki.site.linkRules,
      ReferenceRules.Wikimedia,
      wiki.site.fileRules,
      StyleRules.Wikimedia
    )
    val renderer = HtmlRenderer(site, rules, pages, limits, LuaModules())
    // the text and its revision by one reading: most citations ask whether a text is saved
    val saved = wiki.pages.text(title)
    val state = saved.fold(PageState.Unsaved)(page => PageState.Saved(page.revId))
    val shown = renderer.render(title, saved.fold("")(_.content), Instant.now(), state)
    println(shown.html)
    println(shown.problems.map(_.kind)) // what is shown as it is written, as NoTag(math)

  def api(
      wiki: Wiki[Identity],
      known: ExpansionSite,
      pageRules: PageRules,
      pages: PageSource
  ): Unit =
    import java.time.Instant
    import ua.org.wikimedia.mediawiki4s.modules.Revisions
    import ua.org.wikimedia.mediawiki4s.query.PageResult
    import ua.org.wikimedia.mediawiki4s.wikitext.api.{PageAsked, SavedPage, ServedWiki, WikitextApi}
    import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExpansionSite, Limits, PageSource}
    import ua.org.wikimedia.mediawiki4s.wikitext.html.PageRules
    import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

    val served = new ServedWiki:
      def site: ExpansionSite = known
      def rules: PageRules = pageRules
      def source: PageSource = pages
      def saved(page: PageAsked): Option[SavedPage] =
        val asked = page match
          case PageAsked.Title(title)       => wiki.query.titles(Vector(title))
          case PageAsked.Id(id)             => wiki.query.pageIds(Vector(id))
          case PageAsked.Revision(revision) => wiki.query.revIds(Vector(revision))
        val withText = asked.prop(Revisions(Revisions.ids ++ Revisions.slots))
        for
          case PageResult.Found(id, _, title, found, _) <- withText.pages.all.headOption
          revision <- found.revisions.headOption
          slot <- revision.slots.get("main")
          text <- slot.content
        yield SavedPage(id, revision.revid, title, slot.contentmodel.getOrElse("wikitext"), text)

    val api = WikitextApi(served, LuaModules(), Limits.Default, () => Instant.now())
    val answer = api.answer(
      Vector(
        "action" -> "parse",
        "format" -> "json",
        "formatversion" -> "2",
        "contentmodel" -> "wikitext",
        "text" -> "== History ==\nSee [[Example]]."
      )
    )
    println(answer.json("parse")("text").str)
    println(answer.problems.map(_.kind)) // what is not as the wiki would show it
