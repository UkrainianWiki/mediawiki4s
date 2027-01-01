package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet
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

  /** @param shared
    *   the articles in two or more of its children, of all in them
    */
  private final case class Split(category: CategoryNode, kind: String, shared: Part)

  def apply(graph: CategoryGraph, over: LinkSet, word: String): Vector[SplitOverlap] =
    require(over.links == graph.links, "the links are of another graph")
    val between = s" $word "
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
        Split(category, kind, Part(both, articles))
      }

    val splits = graph.allCategories
      .flatMap { category =>
        val name = graph.name(category).value
        val at = name.lastIndexOf(between)
        // A word that the name starts with splits nothing.
        if at > 0 then read(category, name.substring(at + between.length))
        else None
      }
      .filter(_.shared.whole >= FewestArticles)
      .toVector

    lazy val ofAll = Part.usual(splits.map(_.shared))
    val usual = splits.groupMap(_.kind)(_.shared).map { (kind, shares) =>
      kind -> (if shares.sizeIs < FewestOfKind then ofAll else Part.usual(shares))
    }
    splits
      .filter(split =>
        split.shared.share > LeastShare && split.shared.isOver(TimesUsual, usual(split.kind))
      )
      .sortBy(split => (-split.shared.share, split.category.value))
      .map { split =>
        val shared = split.shared
        SplitOverlap(
          split.category,
          split.kind,
          shared.whole,
          shared.share,
          usual(split.kind).share
        )
      }
