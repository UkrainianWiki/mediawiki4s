package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, Pager, ParamValue}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.PageForm

/** One composed `action=query` request: a page set, the prop modules in call order and whether
  * redirects are resolved. `N` and `V` are the labels and types of a found page's row, one per prop
  * module, and `S` the types of the slice row under the same labels (a fragment, a known page);
  * [[prop]] rejects a module selected twice at compile time.
  *
  * A value is immutable and sends nothing; every method returns a new builder.
  */
final class QueryBuilder[F[_], N <: Tuple, V <: Tuple, S <: Tuple] private[mediawiki4s] (
    wiki: Wiki[F],
    pageSet: PageSet,
    modules: Vector[PropModule[?, ?, ?]],
    resolveRedirects: Boolean
):
  type Row = RowOf[N, V]
  type Slice = RowOf[N, S]

  /** Replaces the page set with these pages, each in any form of a page's title (a `PageTitle`, a
    * `FileName` or a `CategoryName`), sent as its title.
    */
  def titles[A](titles: Seq[A])(using form: PageForm[A]): QueryBuilder[F, N, V, S] =
    withPageSet(PageSet.Titles(titles.map(t => form.title(t).value)))

  /** Replaces the page set. */
  def pageIds(ids: Seq[PageId]): QueryBuilder[F, N, V, S] = withPageSet(PageSet.PageIds(ids))

  /** Replaces the page set. */
  def revIds(ids: Seq[RevisionId]): QueryBuilder[F, N, V, S] = withPageSet(PageSet.RevIds(ids))

  /** Replaces the page set. */
  def generator(module: GeneratorModule): QueryBuilder[F, N, V, S] =
    withPageSet(PageSet.Generated(module))

  /** Appends `(module.name: R)` to the row and `(module.name: P)` to the slice row. */
  def prop[Name <: String & Singleton, R, P](module: PropModule[Name, R, P])(using
      Fields.Distinct[N, Name *: EmptyTuple]
  ): QueryBuilder[F, Tuple.Append[N, Name], Tuple.Append[V, R], Tuple.Append[S, P]] =
    new QueryBuilder(wiki, pageSet, modules :+ module, resolveRedirects)

  def redirects(): QueryBuilder[F, N, V, S] = new QueryBuilder(wiki, pageSet, modules, true)

  /** Complete pages, one batch per step: a page's answers are merged as JSON until `batchcomplete`,
    * then a found page's row is read once from all of them and a known page's slice row likewise.
    * Each page is emitted once per chunk of the page set; the same page reached from two chunks
    * (two spellings of one title, two redirects to one target) is emitted in each. A continuation
    * it hands out is a complete resume token for an equal query on any `Wiki` of the same address.
    */
  def pages: Pager[F, PageResult[Row, Slice]] = run.pages

  /** What each response holds, one response per step, without merging: each page as that answer
    * shows it, its props read as slices. A continuation it takes at the end of a batch resumes any
    * of the three pagers; one it takes inside a batch is marked and resumes `fragments` only:
    * `pages` and `batches` refuse it inside `F`, since they would give the rest of the batch as
    * complete pages.
    */
  def fragments: Pager[F, PageFragment[Slice]] = run.fragments

  /** One item per complete batch, with the title map of the same responses. */
  def batches: Pager[F, QueryBatch[Row, Slice]] = run.batches

  /** The title map of the page set: the same requests without props, every continuation followed.
    */
  def titleMap: F[TitleMap] =
    new QueryBuilder[F, EmptyTuple, EmptyTuple, EmptyTuple](
      wiki,
      pageSet,
      Vector.empty,
      resolveRedirects
    ).batches
      .foldLeft(TitleMap.empty)(_ ++ _.titles)

  private def run: QueryRun[F, Row, Slice] =
    val labels = modules.map(_.name: String)
    new QueryRun(
      wiki,
      plan(_),
      modules,
      cells => RowOf.build[N, V](labels, cells.map(_.asInstanceOf[AnyRef]).toArray),
      cells => RowOf.build[N, S](labels, cells.map(_.asInstanceOf[AnyRef]).toArray)
    )

  /** One request per chunk of the page set. Values are deduplicated keeping the first occurrence
    * and grouped by `limit`, or by the smallest `pageLimit` of the modules when that is smaller. A
    * generator is one request; an empty explicit page set is none.
    */
  private[mediawiki4s] def requests(limit: Int): Vector[ApiRequest] =
    plan(limit) match
      case QueryPlan.Explicit(values, size, request) =>
        values.grouped(size).map(request).toVector
      case QueryPlan.Generated(request) => Vector(request)

  /** The page set as the engine cuts it: the deduplicated values with the chunk size for `limit`
    * and how to build the request of a chunk, or the one request of a generator.
    */
  private[mediawiki4s] def plan(limit: Int): QueryPlan =
    val props =
      if modules.isEmpty then Vector.empty else Vector("prop" -> Multi(modules.map(_.name)))
    val rest =
      (if resolveRedirects then Vector("redirects" -> Flag) else Vector.empty) ++
        modules.flatMap(_.params)
    def request(set: Vector[(String, ParamValue)]) = ApiRequest("query", props ++ set ++ rest)
    def explicit(key: String, values: Seq[String]) =
      val size = modules.flatMap(_.pageLimit).foldLeft(limit)(_ min _)
      if size < 1 then
        throw IllegalArgumentException(s"chunk size $size: a request carries at least one value")
      QueryPlan.Explicit(
        values.distinct.toVector,
        size,
        chunk => request(Vector(key -> Multi(chunk)))
      )
    pageSet match
      case PageSet.Unset =>
        throw IllegalArgumentException("no page set: call titles, pageIds, revIds or generator")
      case PageSet.Titles(values)    => explicit("titles", values)
      case PageSet.PageIds(values)   => explicit("pageids", values.map(_.value.toString))
      case PageSet.RevIds(values)    => explicit("revids", values.map(_.value.toString))
      case PageSet.Generated(module) => QueryPlan.Generated(request(module.generatorParams))

  private def withPageSet(set: PageSet): QueryBuilder[F, N, V, S] =
    new QueryBuilder(wiki, set, modules, resolveRedirects)

object QueryBuilder:

  /** A builder with no page set and no prop module. */
  private[mediawiki4s] def start[F[_]](
      wiki: Wiki[F]
  ): QueryBuilder[F, EmptyTuple, EmptyTuple, EmptyTuple] =
    new QueryBuilder(wiki, PageSet.Unset, Vector.empty, false)
