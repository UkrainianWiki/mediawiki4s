package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import scala.collection.mutable

/** What one block of a dump has, found while the block is packed.
  *
  * @param frame
  *   the block, packed
  * @param codes
  *   its different entities, in their order
  * @param titles
  *   the pages of its items by their wikis
  * @param labels
  *   those of its properties
  * @param length
  *   that of its text, and `lastLine` that of the last line in it, with its end
  * @param lines
  *   how many lines it has
  * @param isLast
  *   whether the end of the dump is in it
  */
private[wikidata] final case class BlockEntities(
    frame: Array[Byte],
    codes: Array[Int],
    titles: Map[String, FoundNames],
    labels: FoundNames,
    length: Int,
    lastLine: Int,
    lines: Long,
    isLast: Boolean
)

private[wikidata] object BlockEntities:

  /** What `add` is given of a block. An entity that it has twice counts by its first line. */
  final class Found(hash: String => Long):

    private val codes = mutable.LinkedHashSet.empty[Int]
    private val titles = mutable.Map.empty[String, FoundNames]
    private val labels = FoundNames()

    def add(line: ItemLine): Unit =
      val code = EntityCode.of(line.id)
      if codes.add(code) then
        if line.id.isProperty then
          for (language, label) <- line.names.labels do
            labels.add(hash(NameHash.labelled(language, label)), code)
        for (site, title) <- line.pagesOn do
          titles.getOrElseUpdate(site, FoundNames()).add(hash(title), code)

    /** @param text
      *   the block, which `frame` has packed
      */
    def ended(text: Array[Byte], frame: Array[Byte], lines: Long, isLast: Boolean): BlockEntities =
      BlockEntities(
        frame,
        codes.toArray,
        titles.toMap,
        labels,
        text.length,
        text.length - Lines.startOf(text, text.length - 1, 0),
        lines,
        isLast
      )
