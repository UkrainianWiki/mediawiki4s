package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.{HtmlCases, PageRules, ReferenceRules, StyleRules}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

/** The wiki of the cases as an API of ours serves it. */
final class CasesWiki(cases: ApiCases) extends ServedWiki:

  private val revisions = cases.pages.map: one =>
    // The page of the project is saved by its canonical name.
    val titles = cases.wiki.site.syntax.titles
    val name = titles.parse(one.title).fold(_ => one.title, titles.format)
    val model =
      titles.parse(one.title).fold(_ => ContentModels.Wikitext, ContentModels.of(_, "$1/doc"))
    SavedPage(PageId(one.page), RevisionId(one.revision), PageTitle(name), model, one.text)
  private val latest = revisions.map(one => one.title -> one).toMap

  val site: ExpansionSite = cases.wiki.site

  val rules: PageRules =
    PageRules(cases.wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)

  val source: PageSource =
    val texts = PageSource.of(latest.view.mapValues(_.text).toMap, site.syntax)
    new PageSource:
      export texts.exist
      override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
        texts.linked(titles)
      override def ids(titles: Vector[PageTitle]): Map[PageTitle, PageId] =
        titles.flatMap(title => latest.get(title).map(title -> _.id)).toMap

      /** The wiki has no file. */
      override def files(names: Vector[FileName]): Map[FileName, FileAnswer] =
        names.map(_ -> FileAnswer.Missing).toMap
      override def filesExist(names: Vector[FileName]): Map[FileName, Boolean] =
        names.map(_ -> false).toMap
      override def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        titles
          .map: title =>
            title -> latest
              .get(title)
              .fold(PageAnswer.Missing)(one => PageAnswer.Found(one.text, Some(one.revision)))
          .toMap

  def saved(page: PageAsked): Option[SavedPage] = page match
    case PageAsked.Title(title)       => latest.get(title)
    case PageAsked.Id(id)             => latest.values.find(_.id == id)
    case PageAsked.Revision(revision) => revisions.find(_.revision == revision)

object CasesWiki:

  /** The API of the cases' wiki, at their time. */
  lazy val api: WikitextApi = apiOf(CasesWiki(ApiCase.saved))

  def apiOf(wiki: CasesWiki): WikitextApi =
    WikitextApi(wiki, LuaModules(), Limits.Default, () => ApiCase.saved.wiki.at)
