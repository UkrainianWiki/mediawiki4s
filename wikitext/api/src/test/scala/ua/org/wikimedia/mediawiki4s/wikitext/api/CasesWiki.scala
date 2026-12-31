package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{FileName, MarkupWords, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.{HtmlCases, PageRules, ReferenceRules, StyleRules}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

/** The wiki of the cases as an API of ours serves it; with `{{#property:}}` when it `hasItems` of
  * Wikidata, which it had not when it answered them.
  */
final class CasesWiki(cases: ApiCases, hasItems: Boolean = false) extends ServedWiki:

  private val revisions = cases.pages.map: one =>
    // The page of the project is saved by its canonical name.
    val titles = cases.wiki.site.syntax.titles
    val name = titles.parse(one.title).fold(_ => one.title, titles.format)
    val model =
      titles.parse(one.title).fold(_ => ContentModels.Wikitext, ContentModels.of(_, "$1/doc"))
    SavedPage(
      PageId(one.page),
      RevisionId(one.revision),
      PageTitle(name),
      model,
      one.text,
      made = one.made
    )
  private val latest = revisions.map(one => one.title -> one).toMap

  val site: ExpansionSite =
    val own = cases.wiki.site
    if hasItems then own.copy(syntax = CasesWiki.withProperty(own.syntax)) else own

  val rules: PageRules =
    PageRules(cases.wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)

  val source: PageSource =
    val texts = PageSource.of(latest.view.mapValues(_.text).toMap, site.syntax)
    new PageSource:
      export texts.exist
      override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
        texts.linked(titles)
      override def revisions(titles: Vector[PageTitle]): Map[PageTitle, LastRevision] =
        titles.flatMap(title => latest.get(title).flatMap(_.made).map(title -> _)).toMap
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
    case PageAsked.Revision(revision) =>
      revisions
        .find(_.revision == revision)
        .map(one => one.copy(isNewest = latest.get(one.title).contains(one)))

object CasesWiki:

  private def withProperty(syntax: WikiSyntax): WikiSyntax =
    val word = "property" -> Set(MarkupWords.Word("#property", caseSensitive = false))
    WikiSyntax.of(syntax.titles, syntax.words.copy(functions = syntax.words.functions + word))

  /** The API of the cases' wiki, at their time. */
  lazy val api: WikitextApi = apiOf(CasesWiki(ApiCase.saved))

  def apiOf(wiki: CasesWiki): WikitextApi =
    WikitextApi(wiki, LuaModules(), Limits.Default, () => ApiCase.saved.wiki.at)
