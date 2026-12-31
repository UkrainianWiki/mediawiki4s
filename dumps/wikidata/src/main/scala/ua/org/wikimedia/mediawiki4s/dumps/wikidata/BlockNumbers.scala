package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.require
import ua.org.wikimedia.mediawiki4s.dumps.BulkOutput

/** In which block of a dump each entity is, while the dump is read: 4 bytes for each number up to
  * the highest, in pages that are made as they are needed. One thread uses it.
  */
private[wikidata] final class BlockNumbers:

  import BlockNumbers.*

  private val items = new Array[Array[Int]](PageCount)
  private val properties = new Array[Array[Int]](PageCount)

  /** Puts the entity `code` in `block`. */
  def add(code: Int, block: Int): Unit =
    val pages = if code < 0 then properties else items
    val number = math.abs(code)
    val at = number >>> PageBits
    if !isThere(pages(at)) then pages(at) = new Array[Int](PageLength)
    pages(at)(number & (PageLength - 1)) = block + 1

  /** For the properties and then the items the place of each page, counted from 1, 0 for one that
    * is not there; after them the pages, each a number of a block and 1 for each entity, 0 for
    * none.
    */
  def write(out: BulkOutput): Unit =
    val pages = properties.toVector ++ items
    val numbers = pages.scanLeft(0)((before, page) => if isThere(page) then before + 1 else before)
    for (page, number) <- pages.zip(numbers.drop(1)) do out.int(if isThere(page) then number else 0)
    pages.filter(isThere).foreach(out.ints)

private[wikidata] object BlockNumbers:

  // As those of `EntityNumbers`, by which the memory is told
  private val PageBits = 16
  private val PageLength = 1 << PageBits
  private val PageCount = 1 << (Integer.SIZE - 1 - PageBits)

  private val PagesFrom = 2L * PageCount * Integer.BYTES

  private def isThere(page: Array[Int]): Boolean = Option(page).isDefined

  /** The memory without which the blocks of so many entities as `numbers` has cannot be noted: the
    * pages, and a quarter more for all else.
    */
  def leastHeap(numbers: EntityNumbers): Long =
    val pages = numbers.pages.toLong * EntityNumbers.PageLength * Integer.BYTES
    pages + pages / Quarter

  private val Quarter = 4

  /** The block of the entity `code` by the file that [[write]] made. */
  def find(file: MappedFile, code: Int): Option[Int] =
    val number = math.abs(code)
    val kind = if code < 0 then 0 else PageCount
    val page = file.int((kind + (number >>> PageBits)).toLong * Integer.BYTES)
    require(page >= 0)
    if page == 0 then None
    else
      val at = (page - 1).toLong * PageLength + (number & (PageLength - 1))
      Some(file.int(PagesFrom + at * Integer.BYTES) - 1).filter(_ >= 0)
