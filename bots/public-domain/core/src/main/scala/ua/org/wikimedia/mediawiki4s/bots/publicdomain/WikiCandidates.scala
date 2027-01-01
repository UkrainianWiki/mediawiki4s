package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.title.{Category, Namespace, PageRef, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.{WikiSyntax, Wikitext}

/** An item that a wiki names as a candidate, with what names it and its pages there. */
final case class Found(
    item: EntityId,
    sources: Vector[Source],
    article: Option[PageTitle],
    wikisource: Option[PageTitle]
)

/** What one reading of a wiki named.
  *
  * @param withoutItem
  *   the named pages without an item, for the review table
  * @param unconfirmed
  *   the pages that a search named and their text does not confirm, for the review table
  */
final case class Candidates(
    found: Vector[Found],
    withoutItem: Vector[PageTitle],
    unconfirmed: Vector[PageTitle] = Vector.empty
)

/** A search answer that did not hold every page found: nothing is made of it. */
final class IncompleteSearch(message: String) extends RuntimeException(message)

/** The authors that uk.wikipedia and uk.wikisource name for a year. */
object WikiCandidates:

  /** uk.wikisource's `Автор`. */
  val AuthorNamespace: Namespace = Namespace(102)

  private val ItemProperty = "wikibase_item"
  private val PosthumousCategory = "Посмертно реабілітовані"
  private val AuthorTemplate = "автор"
  private val RehabilitationField = "реабілітація"

  private def diedCategory(year: Int): String = s"Померли $year"

  /** The articles of `Категорія:Померли {year}`. */
  def died(wikipedia: Wiki[Identity], year: Int): Candidates =
    val titles = articles(wikipedia, diedCategory(year))
    candidates(wikipedia, titles) { (item, title) =>
      Found(item, Vector(Source.DiedCategory(year)), Some(title), None)
    }

  /** The author pages whose template `автор` has `year` as the first year of its field
    * `реабілітація`. The pages are found by a search and confirmed by their text, so a year in
    * other text is not taken. A hit whose page is missing, or has no such call with a year in that
    * field, is `unconfirmed`; one whose field has another year is left out. Fails with
    * [[IncompleteSearch]] on an answer that was cut, and never gives a shorter list, and with
    * [[ua.org.wikimedia.mediawiki4s.DecodeError]] on a page whose text is hidden.
    */
  def rehabilitated(wikisource: Wiki[Identity], year: Int): Candidates =
    val hits = search(wikisource, s"""insource:"$RehabilitationField $year"""")
    val fields = authorFields(wikisource, hits)
    val read = hits.map(title => title -> fields.getOrElse(title, Vector.empty).flatten)
    val confirmed = read.collect { case (title, years) if years.contains(year) => title }
    val unconfirmed = read.collect { case (title, years) if years.isEmpty => title }
    candidates(wikisource, confirmed) { (item, title) =>
      Found(item, Vector(Source.WikisourceAuthor(title, Some(year))), None, Some(title))
    }.copy(unconfirmed = unconfirmed)

  /** What the calls of the template `автор` of each of `pages` write in their field `реабілітація`:
    * the first year of each field that is not empty, `None` for one that writes no year. A page
    * that is gone, or has no such field, is not among them; one whose text is hidden fails the
    * whole reading with [[ua.org.wikimedia.mediawiki4s.DecodeError]].
    */
  def authorFields(
      wikisource: Wiki[Identity],
      pages: Vector[PageTitle]
  ): Map[PageTitle, Vector[Option[Int]]] =
    val texts = textsOf(wikisource, pages)
    lazy val syntax =
      WikiSyntax.of(wikisource.site.titleCodec, wikisource.site.markupWords)
    texts
      .map { (title, text) =>
        title -> Wikitext
          .parse(text, syntax)
          .templates(AuthorTemplate)
          .flatMap(_.value(RehabilitationField))
          .map(RehabilitationHint.written)
          .filterNot(_.isBlank)
          .map(RehabilitationHint.yearsIn(_).headOption)
      }
      .filter((_, fields) => fields.nonEmpty)

  /** The articles of `Категорія:Посмертно реабілітовані`, each with that source, and with a hint
    * for each year that [[RehabilitationHint]] reads in its text. An article that is gone when the
    * texts are read is named all the same, without a hint; one whose text is hidden fails the whole
    * reading with [[ua.org.wikimedia.mediawiki4s.DecodeError]].
    */
  def hinted(wikipedia: Wiki[Identity]): Candidates =
    val titles = articles(wikipedia, PosthumousCategory)
    val texts = textsOf(wikipedia, titles)
    candidates(wikipedia, titles) { (item, title) =>
      val hints = texts
        .get(title)
        .toVector
        .flatMap(RehabilitationHint.years)
        .map(Source.WikipediaHint(title, _))
      Found(item, Source.PosthumouslyRehabilitated +: hints, Some(title), None)
    }

  private def articles(wiki: Wiki[Identity], category: String): Vector[PageTitle] =
    val params =
      CategoryMembersParams(PageRef.category(Category(category))).namespace(Namespace.Main)
    wiki.pager(CategoryMembers(params)).all.map(_.title)

  private def search(wiki: Wiki[Identity], query: String): Vector[PageTitle] =
    val params =
      SearchParams(query).namespace(AuthorNamespace).info(SearchParams.Info.Totalhits)
    val answers = wiki.pager(Search.answers(Search.page, params).posted).all
    val titles = answers.flatMap(_.hits).map(_.title)
    if answers.exists(_.truncated) then
      throw IncompleteSearch(s"search $query: the server truncated an answer")
    answers.headOption.flatMap(_.totalHits).filter(_ > titles.size).foreach { total =>
      throw IncompleteSearch(s"search $query: ${titles.size} of $total pages read")
    }
    titles

  private def textsOf(wiki: Wiki[Identity], titles: Vector[PageTitle]): Map[PageTitle, String] =
    wiki.pages
      .texts(titles)
      .all
      .collect { case PageResult.Found(_, _, title, page, _) => title -> page.content }
      .toMap

  /** `found` for each of `titles` that has an item, the others beside them. */
  private def candidates(wiki: Wiki[Identity], titles: Vector[PageTitle])(
      found: (EntityId, PageTitle) => Found
  ): Candidates =
    val items = itemsOf(wiki, titles)
    val (without, named) = titles.partitionMap { title =>
      items.get(title).map(found(_, title)).toRight(title)
    }
    Candidates(named, without)

  private def itemsOf(wiki: Wiki[Identity], titles: Vector[PageTitle]): Map[PageTitle, EntityId] =
    val props = PageProps(PagePropsParams().prop(ItemProperty))
    wiki.query
      .titles(titles)
      .prop(props)
      .pages
      .all
      .collect { case PageResult.Found(_, _, title, found, _) =>
        title -> found.pageprops.get(ItemProperty).flatMap(EntityId.parse)
      }
      .collect { case (title, Some(item)) => title -> item }
      .toMap
