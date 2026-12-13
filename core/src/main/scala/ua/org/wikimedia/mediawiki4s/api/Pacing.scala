package ua.org.wikimedia.mediawiki4s.api

/** How a write is spaced from the other writes of its wiki (`Pipeline.run`); a read ignores it. */
private[mediawiki4s] enum Pacing:

  /** Takes the write slot, waits until `writeInterval` has passed since the end of the last write,
    * sends, records the end of this write and gives the slot back.
    */
  case Paced

  /** Inside the slot the caller holds (`Pipeline.withWriteSlot`, which alone makes one): takes no
    * permit for it, waits what remains of `writeInterval` since the end of the last write (nothing
    * for the slot's first write, whose wait the slot made; one interval for a write sent again
    * after a refused one), sends and records the end of this write.
    */
  case InSlot(slot: WriteSlot)

  /** Takes no slot, does not wait and is not recorded as a write: the chunks of one upload, whose
    * publication is the paced write.
    */
  case Unpaced

/** Proof that a write slot was taken: only `Pipeline.withWriteSlot` makes one. */
private[mediawiki4s] final class WriteSlot private[api] ()
