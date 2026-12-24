package ua.org.wikimedia.mediawiki4s.id

/** A block's id (MediaWiki's `block.bl_id`, before 1.42 `ipblocks.ipb_id`); not the id of the user
  * or the address blocked. An opaque type over `Long`: the compiler tells it from any other number
  * and refuses one for the other, while the program holds it as a plain `long`, so it costs
  * nothing. It compares with a block id only: `==` with another id or a plain number does not
  * compile. It is sent and read as the number it is (`core`'s `json.IdCodecs`).
  */
opaque type BlockId = Long

object BlockId:
  def apply(id: Long): BlockId = id

  extension (id: BlockId) def value: Long = id

  /** The number, so that a pattern can match an id: `case BlockId(7001L) =>`. */
  def unapply(id: BlockId): Some[Long] = Some(id)

  given Ordering[BlockId] = Ordering.Long

  /** A block id compares with a block id; without this, `==` with another id would compile. */
  given CanEqual[BlockId, BlockId] = CanEqual.derived
