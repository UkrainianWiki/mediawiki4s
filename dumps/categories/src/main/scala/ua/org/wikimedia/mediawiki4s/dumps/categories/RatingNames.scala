package ua.org.wikimedia.mediawiki4s.dumps.categories

import ua.org.wikimedia.mediawiki4s.record.{Importance, Quality, Rating}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** How a wiki names the categories in which its projects put the articles that they rate:
  * `{kind} {project word} {project}[ {level}][ {importance}]`, as "Articles of-project Physics
  * of-level-III of-high-importance".
  *
  * @param project
  *   the word before the name of a project
  */
final case class RatingNames(
    project: String,
    kinds: Vector[RatingNames.Kind],
    levels: Vector[RatingNames.Level],
    importances: Vector[RatingNames.Weight]
):
  import RatingNames.*

  /** What the category `name` says of its articles, `None` when it has another form or only
    * [[isAlmost almost]] this one.
    */
  def read(name: CategoryName): Option[Rating] = parsed(name).filterNot(hasMore)

  private def parsed(name: CategoryName): Option[Rating] =
    for
      (kind, rest) <- begun(name)
      (importance, withLevel) = ended(rest, importances)(_.ending)
      (level, named) = ended(withLevel, levels)(_.ending)
      project <- Some(unquoted(named)).filter(_.nonEmpty)
    yield Rating(
      project,
      kind.quality.orElse(level.flatMap(_.quality)),
      importance.flatMap(_.importance)
    )

  /** Whether `name` begins as such a category does and ends in the last word of a level or an
    * importance, but in none that is known: the wiki may have a new one.
    */
  def isAlmost(name: CategoryName): Boolean = parsed(name).exists(hasMore)

  /** Whether what was taken for the project ends as a level or an importance does. */
  private def hasMore(rating: Rating): Boolean = lastWords(lastWord(rating.project))

  private lazy val lastWords: Set[String] =
    (levels.map(_.ending) ++ importances.map(_.ending)).map(lastWord).toSet

  /** The kind that `name` begins with, and what stands after the project word. */
  private def begun(name: CategoryName): Option[(Kind, String)] =
    val found = kinds.flatMap: kind =>
      val start = s"${kind.start} $project "
      Option.when(name.value.startsWith(start))(kind -> name.value.substring(start.length))
    found.minByOption((_, rest) => rest.length)

object RatingNames:

  /** The words that a name begins with, and the quality that they tell; `None` when the level tells
    * it.
    */
  final case class Kind(quality: Option[Quality], start: String)

  /** The words for a quality; `None` for the unknown one. */
  final case class Level(quality: Option[Quality], ending: String)

  /** The words for an importance; `None` for the unknown one. */
  final case class Weight(importance: Option[Importance], ending: String)

  /** The one of `all` with the longest ending that `text` has, and `text` without it. A `text` that
    * is only an ending names no project, so nothing is left of it.
    */
  private def ended[A](text: String, all: Vector[A])(ending: A => String): (Option[A], String) =
    val whole = s" $text"
    all.filter(one => whole.endsWith(s" ${ending(one)}")).maxByOption(ending(_).length) match
      case Some(one) => (Some(one), whole.dropRight(ending(one).length).trim)
      case None      => (None, text)

  private def lastWord(text: String): String = text.substring(text.lastIndexOf(' ') + 1)

  private val Opening = '«'
  private val Closing = '»'

  /** `name` without the quotation marks around the whole of it. */
  private def unquoted(name: String): String =
    val inside = name.drop(1).dropRight(1)
    val isQuoted = name.length > 1 && name.head == Opening && name.last == Closing &&
      !inside.exists(char => char == Opening || char == Closing)
    if isQuoted then inside.trim else name
