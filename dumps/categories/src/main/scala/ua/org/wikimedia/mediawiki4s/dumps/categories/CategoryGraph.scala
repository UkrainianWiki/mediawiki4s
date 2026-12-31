package ua.org.wikimedia.mediawiki4s.dumps.categories

import java.nio.file.Path
import java.time.LocalDate
import java.util.Arrays

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.dumps.tables.{
  CategoryLinksTable,
  LinkTargetTable,
  PagePropsTable,
  PageTable
}
import ua.org.wikimedia.mediawiki4s.dumps.{DumpRun, DumpTable}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle, TitleText}

/** A category of one [[CategoryGraph]], by its number there: `0 until graph.categories`, in the
  * order of the categories' page ids. It is valid for its graph only. An opaque type over `Int`,
  * held as a plain `int`, in an array too.
  */
opaque type CategoryNode = Int

object CategoryNode:
  /** The category of `number`, one of `0 until graph.categories`, for a program that keeps its own
    * arrays by the numbers.
    */
  def apply(number: Int): CategoryNode = number

  extension (node: CategoryNode) def value: Int = node

  /** A category compares with a category; without this, `==` with another node would compile. */
  given CanEqual[CategoryNode, CategoryNode] = CanEqual.derived

/** An article of one [[CategoryGraph]], by its number there: `0 until graph.articles`, in the order
  * of the articles' page ids. It is valid for its graph only. An opaque type over `Int`.
  */
opaque type ArticleNode = Int

object ArticleNode:
  /** The article of `number`, one of `0 until graph.articles`, for a program that keeps its own
    * arrays by the numbers.
    */
  def apply(number: Int): ArticleNode = number

  extension (node: ArticleNode) def value: Int = node

  /** An article compares with an article; without this, `==` with another node would compile. */
  given CanEqual[ArticleNode, ArticleNode] = CanEqual.derived

/** A link from a category to a subcategory in one [[CategoryGraph]], by its number there:
  * `0 until graph.links`, the links of one parent next to each other. It is valid for its graph
  * only. An opaque type over `Int`.
  */
opaque type LinkId = Int

object LinkId:
  /** The link of `number`, to walk a range that [[CategoryGraph.linksFrom]] gives. */
  def apply(number: Int): LinkId = number

  extension (link: LinkId) def value: Int = link

  /** A link compares with a link; without this, `==` with a node would compile. */
  given CanEqual[LinkId, LinkId] = CanEqual.derived

/** The categories of one wiki as one run of its database dumps has them: each category's
  * subcategories and articles, and the Wikidata items of both. Hidden categories are not in it, nor
  * is a category without a page. An article that is in no category is in it all the same, and so is
  * a category whose page is a redirect.
  *
  * It is held as plain arrays, and its categories, articles and links are numbered, so that a
  * program can walk it many times and keep its own arrays by those numbers. The same rows give the
  * same numbers, in whatever order they came: categories and articles by their page ids, a parent's
  * links by the child's number.
  *
  * Nothing changes it, so several threads may read one graph at once. A category, article or link
  * is of its own graph only: one of another graph is not checked, and gives another page's data or
  * an `ArrayIndexOutOfBoundsException`.
  */
final class CategoryGraph private (
    val wiki: String,
    val date: LocalDate,
    byName: collection.Map[String, Int],
    categoryPages: CategoryGraph.Pages,
    articlePages: CategoryGraph.Pages,
    children: CategoryGraph.Adjacency,
    linkParents: Array[Int],
    incoming: CategoryGraph.Adjacency,
    members: CategoryGraph.Adjacency
):

  /** How many categories it holds. */
  def categories: Int = categoryPages.size

  /** How many articles it holds. */
  def articles: Int = articlePages.size

  /** How many links from a category to a subcategory it holds. */
  def links: Int = linkParents.length

  /** The category called `name`. */
  def category(name: CategoryName): Option[CategoryNode] =
    byName.get(name.value).map(CategoryNode(_))

  /** The name of the category. */
  def name(node: CategoryNode): CategoryName = CategoryName(categoryPages.titles(node.value))

  /** The id of the category's page. */
  def pageId(node: CategoryNode): PageId = PageId(categoryPages.ids(node.value))

  /** The item of the category's page. */
  def item(node: CategoryNode): Option[ItemId] = categoryPages.item(node.value)

  /** The title of the article. */
  def articleTitle(node: ArticleNode): PageTitle =
    TitleText(articlePages.titles(node.value)).inMain

  /** The page id of the article. */
  def articleId(node: ArticleNode): PageId = PageId(articlePages.ids(node.value))

  /** The item of the article. */
  def articleItem(node: ArticleNode): Option[ItemId] = articlePages.item(node.value)

  /** The category a link goes from. */
  def parent(link: LinkId): CategoryNode = CategoryNode(linkParents(link.value))

  /** The subcategory a link goes to. */
  def child(link: LinkId): CategoryNode = CategoryNode(children.targets(link.value))

  /** The numbers of the links from `parent` to its subcategories ([[LinkId.apply]]). */
  def linksFrom(parent: CategoryNode): Range = children.range(parent.value)

  /** The links to `child` from the categories it is in, by the parent's number. */
  def linksTo(child: CategoryNode): Iterator[LinkId] =
    incoming.range(child.value).iterator.map(at => LinkId(incoming.targets(at)))

  /** Gives `use` each article of `node` itself, by the article's number. */
  def foreachArticle(node: CategoryNode)(use: ArticleNode => Unit): Unit =
    members.range(node.value).foreach(at => use(ArticleNode(members.targets(at))))

  /** Every category, in the order of their numbers. */
  def allCategories: Iterator[CategoryNode] =
    Iterator.range(0, categories).map(CategoryNode(_))

  /** Every article, in the order of their numbers. */
  def allArticles: Iterator[ArticleNode] = Iterator.range(0, articles).map(ArticleNode(_))

  /** What the graph is made of, which a file keeps. */
  private[dumps] def data: CategoryGraph.Data =
    CategoryGraph.Data(wiki, date, categoryPages, articlePages, children, incoming, members)

object CategoryGraph:

  /** The tables of a run of today's form, or of the schema's migration: the ones to ask
    * [[DatabaseDumps.latest]] for.
    */
  val Tables: Set[DumpTable] =
    Set(PageTable, CategoryLinksTable, LinkTargetTable, PagePropsTable)

  /** The tables an older run has, whose `categorylinks` names a category by its title: what a run
    * asked for by its date must have. A run that names a membership's category by a link target's
    * id needs `linktarget` too, which [[read]] tells as [[DumpError.NoTable]].
    */
  val OlderTables: Set[DumpTable] = Set(PageTable, CategoryLinksTable, PagePropsTable)

  /** The graph of `run`, from its `page`, `categorylinks` and `page_props` tables, and from
    * `linktarget` where a membership names its category by the id of a link target alone. The
    * columns that the run's `categorylinks` has, read first from its `CREATE TABLE`, tell its form:
    *
    *   - today's has `cl_target_id` and no `cl_to`: every membership by the target's id;
    *   - an older one has `cl_to` and no `cl_target_id`: every membership by the parent's title,
    *     and `linktarget` is not asked for;
    *   - one of the schema's migration has both: a membership by its title, and only one whose
    *     `cl_to` is empty by its `cl_target_id`, `linktarget` being read at the first such. One
    *     with neither is left out, as one in a category without a page is.
    *
    * Categories are the pages of the category namespace, articles the pages of the main namespace
    * that are not redirects; a file's membership is left out. The items and the hidden categories
    * are those of `page_props`.
    *
    * It fails as reading a table does ([[TableReader.foreach]]); a run that needs `linktarget` and
    * lacks it is [[DumpError.NoTable]]. A run of a site that keeps no files always asks for
    * `categorylinks` twice, the first time for its columns alone. `linktarget` is read while
    * `categorylinks` is still open, so only when it is needed does such a run hold two connections,
    * one waiting while the other streams; of one that keeps them, or from a [[DumpFolder]], no
    * connection is held idle.
    *
    * The graph is built in memory. The runs of ukwiki and frwiki (2.8 million articles) are read in
    * a heap of 4 GB; enwiki's (7.3 million articles, 6.9 million links) needed about 10 GB while it
    * was read, and its graph holds 1.4 GB after.
    */
  def read(run: DumpRun): CategoryGraph = CategoryGraphRun(run)

  /** Keeps `graph` in `file`, which is replaced whole or not at all: it is written beside it first,
    * in a folder that is made when it is not there. The file is readable by its owner only.
    */
  def save(graph: CategoryGraph, file: Path): Unit = CategoryGraphFile.save(graph, file)

  /** The graph kept in `file` by [[save]]; `None` when the file is not a whole graph of this
    * version of the format (another version, cut short, or of another shape), so that it can be
    * read from the run again. Its contents have no checksum: a changed byte inside a title or a
    * number is not noticed. A file that cannot be read fails as the `IOException` it is.
    */
  def load(file: Path): Option[CategoryGraph] = CategoryGraphFile.load(file)

  /** What a graph is made of; the rest follows from it. */
  private[dumps] final case class Data(
      wiki: String,
      date: LocalDate,
      categories: Pages,
      articles: Pages,
      children: Adjacency,
      incoming: Adjacency,
      members: Adjacency
  )

  /** The graph of `data`, whose categories' names and whose links' parents it finds again. */
  private[dumps] def of(data: Data): CategoryGraph =
    CategoryGraph(
      data.wiki,
      data.date,
      numberedNames(data.categories),
      data.categories,
      data.articles,
      data.children,
      data.children.sources,
      data.incoming,
      data.members
    )

  private def numberedNames(categories: Pages): collection.Map[String, Int] =
    val byName = mutable.HashMap.empty[String, Int]
    categories.titles.indices.foreach(n => byName.update(categories.titles(n), n))
    byName

  /** The bits of the lower number in a pair packed into a `Long`. */
  private val PairShift = 32

  /** Numbered pages: their ids ascending, their titles with spaces and without a prefix, and their
    * items' numbers, 0 for none.
    */
  private[dumps] final class Pages(
      val ids: Array[Long],
      val titles: Array[String],
      val items: Array[Long]
  ):
    def size: Int = ids.length

    /** The number of the page `id`, negative when it is not one of these. */
    def number(id: Long): Int = Arrays.binarySearch(ids, id)

    def item(number: Int): Option[ItemId] =
      val item = items(number)
      if item == 0 then None else Some(ItemId(item))

  /** The targets of each of a number of sources, those of one source next to each other: the ones
    * of source `n` are at `offsets(n) until offsets(n + 1)` of `targets`.
    */
  private[dumps] final class Adjacency(val offsets: Array[Int], val targets: Array[Int]):
    def range(source: Int): Range = offsets(source) until offsets(source + 1)

    /** The source of each target. */
    def sources: Array[Int] =
      val found = new Array[Int](targets.length)
      (0 until offsets.length - 1).foreach { source =>
        Arrays.fill(found, offsets(source), offsets(source + 1), source)
      }
      found

  /** Pairs of numbers, each a source in the upper half of a `Long` and its target in the lower, so
    * that their order is by source and then by target.
    */
  private object Pair:
    def apply(source: Int, target: Int): Long = (source.toLong << PairShift) | target
    def source(pair: Long): Int = (pair >>> PairShift).toInt
    def target(pair: Long): Int = pair.toInt

  private def sortedOnce(values: Array[Long]): Array[Long] =
    Arrays.sort(values)
    val kept = mutable.ArrayBuilder.make[Long]
    values.indices.foreach { at =>
      if at == 0 || values(at) != values(at - 1) then kept += values(at)
    }
    kept.result()

  /** What `builder` holds, which it goes on holding: a builder that is exactly full gives its own
    * array away in `result()` and cannot be used again until it is cleared and refilled.
    */
  private def held[A](builder: mutable.ArrayBuilder[A]): Array[A] =
    val values = builder.result()
    builder.clear()
    builder.addAll(values)
    values

  /** The adjacency of `pairs`, which are sorted and whose sources are below `sources`. */
  private def adjacency(sources: Int, pairs: Array[Long]): Adjacency =
    val offsets = new Array[Int](sources + 1)
    pairs.foreach(pair => offsets(Pair.source(pair) + 1) += 1)
    (0 until sources).foreach(source => offsets(source + 1) += offsets(source))
    Adjacency(offsets, pairs.map(Pair.target))

  /** Pages as declared, in the order they came. */
  private final class Declared:
    private val ids = mutable.ArrayBuilder.make[Long]
    private val titles = mutable.ArrayBuffer.empty[String]

    def add(id: PageId, title: String): Unit =
      ids += id.value
      titles += title

    /** The pages numbered by their ids, without those of `leftOut`. A page declared twice has the
      * title it was given last.
      */
    def numbered(leftOut: collection.Set[Long]): Pages =
      val declared = held(ids)
      val numbers = sortedOnce(declared.filterNot(leftOut.contains))
      val named = new Array[String](numbers.length)
      declared.indices.foreach { at =>
        val number = Arrays.binarySearch(numbers, declared(at))
        if number >= 0 then named(number) = titles(at)
      }
      Pages(numbers, named, new Array[Long](numbers.length))

  /** Collects the pages of a wiki's two kinds, categories and articles, and what is told of them,
    * in any order. A page id is one page's: of one kind.
    */
  final class Builder(wiki: String, date: LocalDate):
    private val declaredCategories = Declared()
    private val declaredArticles = Declared()
    private val hiddenPages = mutable.HashSet.empty[Long]
    private val itemPages = mutable.ArrayBuilder.make[Long]
    private val itemNumbers = mutable.ArrayBuilder.make[Long]

    // A wiki has millions of memberships: each is held as two numbers, its category's name once.
    private val memberPages = mutable.ArrayBuilder.make[Long]
    private val memberCategories = mutable.ArrayBuilder.make[Int]
    private val namedCategories = mutable.HashMap.empty[String, Int]

    /** A category that has a page. */
    def category(id: PageId, name: CategoryName): Unit = declaredCategories.add(id, name.value)

    /** An article: a page of the main namespace that is not a redirect. */
    def article(id: PageId, title: PageTitle): Unit = declaredArticles.add(id, title.value)

    /** The item of a page of either kind. */
    def item(page: PageId, item: ItemId): Unit =
      itemPages += page.value
      itemNumbers += item.value

    /** A category that takes no part in the graph. */
    def hidden(category: PageId): Unit = hiddenPages += category.value

    /** The page, of either kind, is in the category called `category`. */
    def member(page: PageId, category: CategoryName): Unit =
      memberPages += page.value
      memberCategories += namedCategories.getOrElseUpdate(category.value, namedCategories.size)

    /** The graph of what was told so far. The builder may be told more afterwards, for a graph of
      * its own.
      */
    def result(): CategoryGraph =
      val categories = declaredCategories.numbered(hiddenPages)
      val articles = declaredArticles.numbered(Set.empty[Long])
      setItems(categories, articles)
      val byName = numberedNames(categories)
      val (linkPairs, articlePairs) = resolve(categories, articles, byName)

      val children = adjacency(categories.size, linkPairs)
      val linkParents = linkPairs.map(Pair.source)
      val reversed = Array.tabulate(linkPairs.length) { link =>
        Pair(children.targets(link), link)
      }
      Arrays.sort(reversed)
      CategoryGraph(
        wiki,
        date,
        byName,
        categories,
        articles,
        children,
        linkParents,
        adjacency(categories.size, reversed),
        adjacency(categories.size, articlePairs)
      )

    private def setItems(categories: Pages, articles: Pages): Unit =
      val pages = held(itemPages)
      val numbers = held(itemNumbers)
      val kinds = Vector(categories, articles)
      pages.indices.foreach { at =>
        kinds.foreach { kind =>
          val number = kind.number(pages(at))
          if number >= 0 then kind.items(number) = numbers(at)
        }
      }

    /** The memberships of the graph's pages in the graph's categories, each once and sorted: the
      * links, a category and its subcategory, and the articles, a category and its article.
      */
    private def resolve(
        categories: Pages,
        articles: Pages,
        byName: collection.Map[String, Int]
    ): (Array[Long], Array[Long]) =
      val named = new Array[Int](namedCategories.size)
      namedCategories.foreach((name, at) => named(at) = byName.getOrElse(name, -1))
      val pages = held(memberPages)
      val inCategories = held(memberCategories)
      val links = mutable.ArrayBuilder.make[Long]
      val ofArticles = mutable.ArrayBuilder.make[Long]
      pages.indices.foreach { at =>
        val parent = named(inCategories(at))
        if parent >= 0 then
          val child = categories.number(pages(at))
          if child >= 0 then links += Pair(parent, child)
          else
            val article = articles.number(pages(at))
            if article >= 0 then ofArticles += Pair(parent, article)
      }
      (sortedOnce(links.result()), sortedOnce(ofArticles.result()))
