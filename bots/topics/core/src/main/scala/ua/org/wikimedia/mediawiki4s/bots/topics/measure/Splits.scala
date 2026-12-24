package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.{LinkSet, Titles}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** A split of a category, "X за Y", whose children share far more articles than is usual.
  *
  * @param kind
  *   the words after the split's word, "країною"
  * @param articles
  *   how many articles lie directly in its children
  * @param share
  *   those that lie directly in two or more of the children, over `articles`
  * @param usual
  *   the median share of the splits of its kind, or of all splits when its kind has fewer than five
  */
final case class SplitOverlap(
    category: CategoryNode,
    kind: String,
    articles: Int,
    share: Double,
    usual: Double
)

/** The splits of a graph by a word of its titles, and how much their children overlap. */
private[measure] object Splits:

  /** A split with fewer articles tells too little. */
  private val FewestArticles = 50

  /** A split is listed when its share is over this many times its kind's usual one, ... */
  private val TimesUsual = 3

  /** ... and over this part. */
  private val LeastShare = 0.2

  /** A kind with fewer splits has no usual share of its own. */
  private val FewestOfKind = 5

  private final case class Split(category: CategoryNode, kind: String, articles: Int, share: Double)

  def apply(graph: CategoryGraph, over: LinkSet, word: String): Vector[SplitOverlap] =
    require(over.links == graph.links, "the links are of another graph")
    val between = s"_${word}_"
    // For each article, the last split that met it in one child, and in a second one.
    val once = new Array[Int](graph.articles)
    val twice = new Array[Int](graph.articles)
    // For each article, the last child it was met in.
    val inChild = new Array[Int](graph.articles)

    def read(category: CategoryNode, kind: String): Option[Split] =
      val children = graph
        .linksFrom(category)
        .map(LinkId(_))
        .filter(over.contains)
        .map(graph.child)
        .filter(_ != category)
      Option.when(children.sizeIs > 1) {
        // A split's mark is not 0, which no split has.
        val mark = category.value + 1
        val (articles, both) = children.foldLeft((0, 0)) { (counts, child) =>
          // scalafix:off DisableSyntax.var
          // Counted while the graph gives the child's articles.
          var (held, shared) = counts
          graph.foreachArticle(child) { article =>
            val at = article.value
            if once(at) != mark then
              once(at) = mark
              held += 1
            else if inChild(at) != child.value && twice(at) != mark then
              twice(at) = mark
              shared += 1
            inChild(at) = child.value
          }
          // scalafix:on DisableSyntax.var
          (held, shared)
        }
        Split(category, kind, articles, Shares.of(both, articles))
      }

    val splits = graph.allCategories
      .flatMap { category =>
        val title = graph.title(category)
        val at = title.lastIndexOf(between)
        // A word that the title starts with splits nothing.
        if at > 0 then read(category, Titles.spaced(title.substring(at + between.length)))
        else None
      }
      .filter(_.articles >= FewestArticles)
      .toVector

    def median(shares: Vector[Double]): Double =
      val sorted = shares.sorted
      Median.of(sorted.size, sorted(_))
    lazy val ofAll = median(splits.map(_.share))
    val usual = splits.groupMap(_.kind)(_.share).map { (kind, shares) =>
      kind -> (if shares.sizeIs < FewestOfKind then ofAll else median(shares))
    }
    splits
      .filter(split => split.share > LeastShare && split.share > TimesUsual * usual(split.kind))
      .sortBy(split => (-split.share, split.category.value))
      .map { split =>
        SplitOverlap(split.category, split.kind, split.articles, split.share, usual(split.kind))
      }
