package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}

/** The lookups of pages. */
private[replicas] object PageLookups:

  private val About = "the pages"
  private val Select = Sql("SELECT ") ++ Sql.columns(Page.Columns) ++ Sql(" FROM page WHERE ")

  def byId(wiki: WikiReplica, ids: Seq[PageId]): Map[PageId, Page] =
    pages(wiki, ids)(part => Vector(Sql.in("page_id", part.map(_.value))))
      .map(page => page.id -> page)
      .toMap

  def byTitle(wiki: WikiReplica, titles: Seq[Title]): Map[Title, Page] =
    val asked = titles.filter(_.interwiki.isEmpty)
    // Sorted, so that a namespace's titles are spread over no more queries than they need.
    val found = pages(wiki, asked.map(plain).distinct.sortBy(_.ns.value))(ofNamespaces)
      .map(page => page.title -> page)
      .toMap
    asked.flatMap(title => found.get(plain(title)).map(title -> _)).toMap

  /** The title that the page's row has. */
  private def plain(title: Title): Title = Title(title.ns, title.text)

  private def ofNamespaces(titles: Vector[Title]): Vector[Sql] =
    titles.map(_.ns).distinct.map(ns => ofNamespace(ns, titles.filter(_.ns == ns)))

  private def ofNamespace(ns: Namespace, titles: Vector[Title]): Sql =
    Sql("page_namespace = ") ++ Sql.value(ns.value.toLong) ++ Sql(" AND ") ++
      Sql.in("page_title", titles.map(title => Sql.title(title.text)))

  /** The pages of `values`, for each part of which `where` gives the conditions to ask by. */
  private def pages[A](wiki: WikiReplica, values: Seq[A])(
      where: Vector[A] => Vector[Sql]
  ): Vector[Page] =
    wiki.listed(values, About, Page.Columns)(part => where(part).map(Select ++ _))(Page.of(_, 0))
