package ua.org.wikimedia.mediawiki4s.dumps

/** A link target's id on its wiki (MediaWiki's `lt_id`): the row of the `linktarget` table that
  * holds the namespace and title a link, a template use or a category membership points to, whether
  * or not such a page exists. Only the dumps show it, never the API. An opaque type over `Long`:
  * the compiler tells it from any other number (a page's id above all) and refuses one for the
  * other, while the program holds it as a plain `long`. It compares with a link target id only:
  * `==` with a page id or a plain number does not compile.
  */
opaque type LinkTargetId = Long

object LinkTargetId:
  def apply(id: Long): LinkTargetId = id

  extension (id: LinkTargetId) def value: Long = id

  /** The number, so that a pattern can match an id: `case LinkTargetId(7L) =>`. */
  def unapply(id: LinkTargetId): Some[Long] = Some(id)

  given Ordering[LinkTargetId] = Ordering.Long

  /** A link target id compares with a link target id; without this, `==` with another id would
    * compile.
    */
  given CanEqual[LinkTargetId, LinkTargetId] = CanEqual.derived
