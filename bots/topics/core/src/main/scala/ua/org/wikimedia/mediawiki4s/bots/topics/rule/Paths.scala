package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.util.function.LongPredicate

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{CategoriesByNumber, Facts, Once}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, ItemId, LinkId}

/** A path in one direction. */
private[rule] trait Walk:

  /** Whether `use` accepts one of the ends that the path leads to from `start`. It is asked until
    * it does, about one end several times when several ways lead there.
    */
  def exists(start: Long, search: Search, use: LongPredicate): Boolean

/** Whether a value is one of those looked for. */
private[rule] trait Reached:
  def holds(value: Long, search: Search): Boolean

/** All that a path leads to from a constant: by the path, whether from its subject, and the
  * constant.
  */
private[rule] type Closures = Once[(Path, Boolean, Long), LongSet]

/** The paths of rules over `facts`, whose values are those of a [[Search]].
  *
  * @param closures
  *   what constants lead to, walked once for all who share them
  */
private[rule] final class Paths(facts: Facts, closures: Closures):

  private val graph = facts.graph
  private val statements = facts.statements

  /** From a path's subject to its objects. */
  def forwards(path: Path): Walk = walk(path, forward = true)

  /** From a path's object to its subjects. */
  def backwards(path: Path): Walk = walk(path, forward = false)

  private def walk(path: Path, forward: Boolean): Walk = path match
    case Path.Step(predicate) => if forward then objects(predicate) else subjects(predicate)
    case Path.Then(a, b)      =>
      val first = walk(if forward then a else b, forward)
      val second = walk(if forward then b else a, forward)
      (start, search, use) =>
        first.exists(start, search, middle => second.exists(middle, search, use))
    case Path.Or(a, b) =>
      val one = walk(a, forward)
      val other = walk(b, forward)
      (start, search, use) => one.exists(start, search, use) || other.exists(start, search, use)
    case Path.Repeat(step, least) =>
      val once = walk(Path.Step(step), forward)
      (start, search, use) => repeated(once, least, start, LongSet(), search, use)

  /** Walks `step` again and again from `start`, each value once, which is added to `seen`; so it
    * ends on loops.
    */
  private def repeated(
      step: Walk,
      least: Int,
      start: Long,
      seen: LongSet,
      search: Search,
      use: LongPredicate
  ): Boolean =
    val visit: LongPredicate = value => seen.add(value) && use.test(value)
    @tailrec def from(at: Int): Boolean =
      at < seen.size && (step.exists(seen(at), search, visit) || from(at + 1))
    val first = if least == 0 then visit.test(start) else step.exists(start, search, visit)
    first || from(0)

  /** All that `path` leads to from `constant`, each once, from its subject when `forward`. Nothing
    * may be added to the set, which others read too.
    */
  def ends(path: Path, forward: Boolean, constant: Long, search: Search): LongSet =
    closures((path, forward, constant)) {
      val found = LongSet()
      walk(path, forward).exists(
        constant,
        search,
        end =>
          found.add(end): Unit
          false
      ): Unit
      found
    }

  /** Whether `path` leads from a value to `end`. What a path ends with when it is repeated is
    * walked once, backwards from `end`, and then only looked up.
    */
  def reaching(path: Path, end: Long, search: Search): Reached = path match
    case Path.Step(_) =>
      val step = forwards(path)
      (value, searching) => step.exists(value, searching, _ == end)
    case Path.Then(a, b) =>
      val first = forwards(a)
      val rest = reaching(b, end, search)
      (value, searching) => first.exists(value, searching, rest.holds(_, searching))
    case Path.Or(a, b) =>
      val one = reaching(a, end, search)
      val other = reaching(b, end, search)
      (value, searching) => one.holds(value, searching) || other.holds(value, searching)
    case Path.Repeat(_, _) =>
      val starts = ends(path, forward = false, end, search)
      (value, _) => starts.contains(value)

  private def objects(predicate: Predicate): Walk = predicate match
    case Predicate.InCategory =>
      ofCategory { (node, search, use) =>
        graph.linksTo(node).exists { link =>
          search.spend(1)
          use.test(graph.parent(link).value)
        }
      }
    // A text is the category whose name it is.
    case Predicate.Label => ofCategory((node, _, use) => use.test(node.value))
    case Predicate.About =>
      ofCategory((node, _, use) => graph.item(node).exists(item => use.test(item.value)))
    case Predicate.Pages         => ofCategory((node, _, use) => use.test(facts.pages(node)))
    case Predicate.Subcategories =>
      ofCategory((node, _, use) => use.test(facts.subcategories(node)))
    case Predicate.Direct(property) =>
      (item, search, use) => one(statements.values(property, ItemId(item)), search, use)

  private def subjects(predicate: Predicate): Walk = predicate match
    case Predicate.InCategory =>
      ofCategory { (node, search, use) =>
        graph.linksFrom(node).exists { link =>
          search.spend(1)
          use.test(graph.child(LinkId(link)).value)
        }
      }
    case Predicate.Label            => ofCategory((node, _, use) => use.test(node.value))
    case Predicate.About            => numbered(facts.byItem)
    case Predicate.Pages            => numbered(facts.byPages)
    case Predicate.Subcategories    => numbered(facts.bySubcategories)
    case Predicate.Direct(property) =>
      (item, search, use) => one(statements.subjects(property, ItemId(item)), search, use)

  private trait OfCategory:
    def exists(node: CategoryNode, search: Search, use: LongPredicate): Boolean

  private def ofCategory(walk: OfCategory): Walk = (start, search, use) =>
    search.spend(1)
    start != Search.NoCategory && walk.exists(CategoryNode(start.toInt), search, use)

  private def numbered(categories: CategoriesByNumber): Walk = (number, search, use) =>
    categories.exists(
      number,
      node =>
        search.spend(1)
        use.test(node)
    )

  private def one(items: IArray[ItemId], search: Search, use: LongPredicate): Boolean =
    // They were copied, all of them.
    search.spend(items.length + 1)
    @tailrec def from(at: Int): Boolean =
      at < items.length && (use.test(items(at).value) || from(at + 1))
    from(0)
