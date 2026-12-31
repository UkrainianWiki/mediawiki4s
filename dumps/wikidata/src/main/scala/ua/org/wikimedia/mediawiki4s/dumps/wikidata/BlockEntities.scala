package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import scala.collection.mutable

/** What one block of a dump has, found while the block is packed.
  *
  * @param frame
  *   the block, packed
  * @param codes
  *   its entities, in their order
  * @param titles
  *   the pages of its items by their wikis
  * @param labels
  *   those of its properties
  * @param isLast
  *   whether the end of the dump is in it
  */
private[wikidata] final case class BlockEntities(
    frame: Array[Byte],
    codes: Array[Int],
    titles: Map[String, FoundNames],
    labels: FoundNames,
    isLast: Boolean
)

private[wikidata] object BlockEntities:

  /** What `add` is given of a block. */
  final class Found(hash: String => Long):

    private val codes = mutable.ArrayBuilder.ofInt()
    private val titles = mutable.Map.empty[String, FoundNames]
    private val labels = FoundNames()

    def add(line: ItemLine): Unit =
      val code = EntityCode.of(line.id)
      codes += code
      if line.id.isProperty then
        for (language, label) <- line.names.labels do
          labels.add(hash(NameHash.labelled(language, label)), code)
      for (site, title) <- line.pagesOn do
        titles.getOrElseUpdate(site, FoundNames()).add(hash(title), code)

    def ended(frame: Array[Byte], isLast: Boolean): BlockEntities =
      BlockEntities(frame, codes.result(), titles.toMap, labels, isLast)
