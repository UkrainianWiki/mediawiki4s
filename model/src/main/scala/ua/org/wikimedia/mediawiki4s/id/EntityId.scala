package ua.org.wikimedia.mediawiki4s.id

/** The id of an item (`Q42`) or a property (`P31`) of Wikidata, or of another wiki with Wikibase.
  * An opaque type over `String`, which only [[EntityId.parse]] makes, so that it is always one that
  * Wikibase takes; it compares with an entity's id only. Lexemes and media files have no
  * `EntityId`.
  */
opaque type EntityId = String

object EntityId:

  /** The id that `text` is, in either case of its letter (`q42`); `None` for what Wikibase refuses
    * too: zeros before the number, blanks around it, a number over 2147483647.
    */
  def parse(text: String): Option[EntityId] = text match
    case Form(kind, number) if number.toLong <= Int.MaxValue => Some(kind.toUpperCase + number)
    case _                                                   => None

  private val Form = "([QqPp])([1-9][0-9]{0,9})".r

  extension (id: EntityId)
    def value: String = id
    def isProperty: Boolean = id.startsWith("P")

  /** An entity's id compares with one of its kind only. */
  given CanEqual[EntityId, EntityId] = CanEqual.derived
