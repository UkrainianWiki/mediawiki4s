package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Property
import ua.org.wikimedia.mediawiki4s.bots.topics.project.ProjectName
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** What an `except` line takes away from a topic: a rule by its name, or a lock by its category. */
enum Excepted:
  case OfRule(name: String)
  case OfLock(category: CategoryName)

/** An `except` line. */
final case class Except(what: Excepted, reason: String)

/** An `inside` or `outside` line: an article with a statement of `property` and `item`, with
  * `subclasses` of the item too, belongs to the topic or does not.
  */
final case class Statement(property: Property, item: ItemId, subclasses: Boolean, reason: String)

/** A `project` line: the project of the wiki whose ratings of the articles are the topic's own. */
enum OwnProject:
  case Named(project: String)

  /** `-`: no project of the wiki is the topic's, also not one that has its name. */
  case NoProject

/** A file of `topics/`: what holds for one topic only.
  *
  * @param topic
  *   the topic's category
  * @param marks
  *   its own `link` lines, each a [[Mark.OfLink]]
  * @param project
  *   its `project` line
  * @param beside
  *   its `project` line of another wiki, whose project the topic is compared with
  */
final case class TopicFile(
    topic: CategoryName,
    except: Vector[Except],
    inside: Vector[Statement],
    outside: Vector[Statement],
    marks: Vector[Mark],
    project: Option[OwnProject],
    beside: Option[ProjectName]
)
