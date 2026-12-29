package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.util.concurrent.atomic.LongAdder

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.dumps.TableReader
import ua.org.wikimedia.mediawiki4s.dumps.pages.{PageFile, PageText}
import ua.org.wikimedia.mediawiki4s.dumps.tables.{LinkTargetTable, TemplateLinksTable}
import ua.org.wikimedia.mediawiki4s.title.{PageTitle, TitleCodec}
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, MarkupUse, WikiSyntax, Wikitext}

/** A name of the markup: its `kind` as `parser-features/names.json` has it (`tag`, `call`, a
  * function or a variable, `switch`), or `library`, one of Lua.
  */
final case class UsedName(kind: String, name: String)

/** In how many pages a name is used.
  *
  * @param own
  *   counted pages whose own text has it
  * @param all
  *   those that have it themselves or by what they transclude
  * @param scans
  *   scanned pages of a Wikisource whose own text has it
  */
final case class NameCount(name: UsedName, own: Long, all: Long, scans: Long)

/** The use of a wiki's markup.
  *
  * @param pages
  *   how many pages were counted
  * @param scans
  *   how many scanned pages there are, which are not among them
  * @param lacking
  *   how many of the pages that the counted ones transclude are not in the files
  * @param names
  *   each name that is used, in the order of kinds and names
  */
final case class Counted(pages: Long, scans: Long, lacking: Long, names: Vector[NameCount]):

  /** As a TSV file, under a comment with the numbers. */
  def lines(wiki: String, date: String): Vector[String] =
    val head = s"# wiki=$wiki date=$date pages=${pages.toString} scans=${scans.toString} " +
      s"lacking=${lacking.toString}"
    Vector(head, "kind\tname\town\tall\tscans") ++ names.map: one =>
      Vector(
        one.name.kind,
        one.name.name,
        one.own.toString,
        one.all.toString,
        one.scans.toString
      ).mkString("\t")

/** Counts which names of its markup the pages of a wiki use, over its dumps, on `threads` threads.
  * A page uses what stands in its own text and in each page that `templatelinks` names for it, read
  * as transcluded; that table names the templates inside others too. It is an upper bound: a branch
  * may never be taken.
  */
final class MarkupCount(wiki: CountedWiki, threads: Int):

  import MarkupCount.*

  /** The count over all `files` of the wiki's pages and the two tables of the same run. */
  def of(files: Vector[PageFile], links: TableReader, targets: TableReader): Counted =
    val called = calledIn(links)
    val byTitle = titlesOf(called, targets, files.head.head.titleCodec)
    val names = NameNumbers()
    val read = files
      .map(_.fold(threads)(Part())(add(names, byTitle), _.join(_)))
      .reduce(_.join(_))
    val rows = TemplateLinksTable.from ++ TemplateLinksTable.targetId
    links.foreach(TemplateLinksTable)(rows) { row =>
      for
        page <- read.uses.get(row.from.value)
        template <- read.called.get(row.targetId.value)
      do page |= template
    }: Unit
    counted(read, names, called.size - read.found.sum)

  /** The ids of what the counted pages transclude. */
  private def calledIn(links: TableReader): mutable.Set[Long] =
    links.fold(TemplateLinksTable, threads)(
      TemplateLinksTable.fromNamespace ++ TemplateLinksTable.targetId
    )(mutable.Set.empty[Long])(
      (ids, row) => if wiki.counted(row.fromNamespace) then ids += row.targetId.value else ids,
      _ ++= _
    )

  private def titlesOf(
      called: mutable.Set[Long],
      targets: TableReader,
      codec: TitleCodec
  ): mutable.Map[PageTitle, Long] =
    targets.fold(LinkTargetTable, threads)(
      LinkTargetTable.id ++ LinkTargetTable.namespace ++ LinkTargetTable.title
    )(mutable.Map.empty[PageTitle, Long])(
      (titles, row) =>
        if called(row.id.value) then
          codec.title(row.namespace, row.title).foreach(titles.update(_, row.id.value))
        titles
      ,
      _ ++= _
    )

  private def add(names: NameNumbers, byTitle: mutable.Map[PageTitle, Long])(
      part: Part,
      page: PageText
  ): Part =
    val target = byTitle.get(page.title)
    if target.isDefined then part.found.increment()
    if page.redirect.isEmpty then
      val isScan = wiki.scans.contains(page.namespace)
      val isCounted = wiki.counted(page.namespace)
      lazy val own = names.of(usedIn(page, Wikitext.parse))
      if isScan then
        part.scans.increment()
        part.ofScans.add(own)
      if isCounted then
        part.own.add(own)
        part.uses.update(page.id.value, own.clone)
      target.foreach: id =>
        val use =
          if Sections.findFirstIn(page.text).isEmpty then own
          else names.of(usedIn(page, Wikitext.parseTranscluded))
        if !use.isEmpty then part.called.update(id, use)
    part

  private def usedIn(page: PageText, parse: (String, WikiSyntax) => Document): Set[UsedName] =
    if WikitextModels(page.model) then
      namesOf(parse(page.text, wiki.syntax).markupUsed(wiki.switches))
    else if page.model == ModuleModel then
      val use = ModuleUse.of(page.text, wiki)
      namesOf(use.markup) ++ use.libraries.map(UsedName("library", _))
    else Set.empty

object MarkupCount:

  /** The content models whose text is wikitext; the second is a Wikisource's scanned page. */
  private val WikitextModels = Set("wikitext", "proofread-page")
  private val ModuleModel = "Scribunto"

  /** Without one of these a page reads the same as viewed and as transcluded. */
  private val Sections = "(?i)<(?:noinclude|includeonly|onlyinclude)".r

  /** What was read of a part of the pages; it is changed as they are read. */
  private final class Part:
    val own: NameTally = NameTally()
    val ofScans: NameTally = NameTally()
    val scans: LongAdder = LongAdder()
    val found: LongAdder = LongAdder()

    /** By the ids of the counted pages: what each uses. */
    val uses: mutable.LongMap[mutable.BitSet] = mutable.LongMap.empty

    /** By the ids of `linktarget`: what a page that is transcluded brings. */
    val called: mutable.LongMap[mutable.BitSet] = mutable.LongMap.empty

    def join(other: Part): Part =
      own.join(other.own)
      ofScans.join(other.ofScans)
      scans.add(other.scans.sum)
      found.add(other.found.sum)
      uses ++= other.uses
      called ++= other.called
      this

  private def namesOf(use: MarkupUse): Set[UsedName] =
    use.tags.map(UsedName("tag", _)) ++
      (use.functions ++ use.variables).map(UsedName("call", _)) ++
      use.switches.map(UsedName("switch", _))

  private def counted(read: Part, names: NameNumbers, lacking: Long): Counted =
    val all = NameTally()
    read.uses.values.foreach(all.add)
    val lines = names.all.map: (name, number) =>
      NameCount(name, read.own.of(number), all.of(number), read.ofScans.of(number))
    Counted(
      read.uses.size.toLong,
      read.scans.sum,
      lacking,
      lines
        .filter(one => one.all > 0 || one.scans > 0)
        .sortBy(one => (one.name.kind, one.name.name))
    )
