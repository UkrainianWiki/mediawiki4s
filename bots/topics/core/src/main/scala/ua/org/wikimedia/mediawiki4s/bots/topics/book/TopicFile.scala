package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.bots.topics.Property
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

/** A file of `topics/`: what holds for one topic only.
  *
  * @param topic
  *   the topic's category
  * @param marks
  *   its own `link` lines, each a [[Mark.Link]]
  * @param project
  *   the project of the wiki whose ratings of the articles count first
  */
final case class TopicFile(
    topic: CategoryName,
    except: Vector[Except],
    inside: Vector[Statement],
    outside: Vector[Statement],
    marks: Vector[Mark],
    project: Option[String]
)
