package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.IdentityHashMap

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.Quotes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.TagFilter
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.{Made, Part, Passage}
import ua.org.wikimedia.mediawiki4s.wikitext.html.files.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.maps.{MapHtml, MapIds, PageMap}
import ua.org.wikimedia.mediawiki4s.wikitext.html.tags.{MadeHtml, OwnMade, PageWriting}

/** The steps that each text of a page goes through by itself, the page's own and those that its
  * tags have made (`Parser::internalParse`). What they find is the page's: the links of all texts
  * are asked about at once, and those without words counted on from one text to the next.
  */
final private[html] class FirstSteps(
    site: ExpansionSite,
    rules: PageRules,
    source: PageSource,
    limits: Limits,
    title: PageTitle,
    revision: Option[RevisionId],
    expansion: Expansion,
    tags: PageTags,
    length: Int
):

  import FirstSteps.*

  private val marks = expansion.marks
  private val filter = TagFilter(site.syntax.words.protocols)
  val aside: SetAside =
    SetAside(
      marks,
      limits,
      Notices(site.messages),
      filter.attributes,
      tags.partsOf(_).map(parts => () => htmlOf(parts))
    )
  private val tables = TableMarkup(filter.attributes, aside.all)
  private val switches = Switches(site.syntax.words)
  private val titles = Titles(site.syntax.titles)

  /** Without the prefixes of this wiki, which only the links of a text have to tell. */
  private val named = Titles.of(site)
  val holders: LinkHolders = LinkHolders(site, rules.links, titles, source, title)
  private val protocols = Protocols(site.syntax.words.protocols)
  private val page = titles.parsed(title).getOrElse(Title(Namespace.Main, TitleText(title.value)))
  private val web = WebLinks(page, site, rules.links)
  private val external =
    ExternalLinks(protocols, web, Numbers.onPage(page, site, _))
  private val files = PageFiles(source, titles, expansion.files)
  private val links = LinkHtml(site, rules.links, titles, holders.notices)
  private val words = FileWords(site.syntax.words)
  private val pictures =
    Pictures(rules.files, site, words, files, protocols, named, holders, links, web, aside.all)
  private val galleries = Galleries(pictures, words, filter.attributes, links)
  private val internal =
    InternalLinks(
      page,
      site,
      rules.links,
      protocols,
      titles,
      holders,
      pictures,
      external.read,
      marks.item
    )
  private val free = FreeLinks(protocols, web, titles, site, rules.links.magicLinks)

  private val imageMaps =
    ImageMapHtml(pictures, titles, site.general, links, holders, web, aside.all)

  private val timelines = Timelines(source, rules.files, site.syntax.words.protocols)

  private val maps = rules.maps.map(MapHtml(_, site.general, title, revision))
  private val idsOfMaps = MapIds()

  private val writing = PageWriting(htmlOf(_: Vector[Part]))

  private val htmlOfMade = IdentityHashMap[Made, String]
  private val problemsOfMade = IdentityHashMap[Made, Vector[Problem.Kind]]

  /** Asks at once about the files that `text` and what the tags have made seem to show, and what
    * else the tags have to ask, each kind at once.
    */
  def askForFiles(text: String, made: Vector[Made]): Unit =
    val ofTags = made.flatMap:
      case passage: Passage         => internal.filesIn(passage.expanded.text)
      case gallery: Gallery         => gallery.files
      case map: ImageMap            => imageMaps.filesOf(map)
      case own: OwnMade             => own.files(writing)
      case _: Timeline | _: PageMap => Vector.empty
    files.ask(internal.filesIn(text) ++ ofTags)
    timelines.ask(made.collect { case timeline: Timeline => timeline })
    tags.ask()

  /** `used` and what the links and the files of the texts read so far were asked for. */
  def withUsed(used: Used): Used = files.withUsed(holders.withUsed(used))

  /** Where the texts read so far lead to. */
  def pageLinks: PageLinks = internal.linksWith(web.addresses)

  /** What is not as MediaWiki has it in the links read so far. */
  def met: Vector[Met] = internal.problems

  def htmlOf(parts: Vector[Part]): String =
    parts
      .map:
        case Part.Html(html) => html
        case Part.Of(made)   => htmlOf(made)
      .mkString

  private def htmlOf(made: Made): String = Option(htmlOfMade.get(made)).getOrElse("")

  /** What `tag`, which was read while the page was expanded, shows that is not as MediaWiki has it.
    */
  def problemsOf(tag: Tag): Vector[Problem.Kind] =
    tags
      .partsOf(tag)
      .getOrElse(Vector.empty)
      .flatMap:
        case Part.Of(made) => Option(problemsOfMade.get(made)).getOrElse(Vector.empty)
        case Part.Html(_)  => Vector.empty
      .distinct

  /** Reads the page's own text, after the texts `before` that its tags have made. */
  def page(expansion: Expansion, before: Vector[HalfParsed]): HalfParsed =
    // That one of them forbids a contents box, or has the place for it, is not forgotten.
    val switches = before.flatMap(_.switches).filter(OfContents).toSet
    val first = before.lastOption.fold(0)(_.end)
    readText(expansion.marked, expansion.pieces, first, own => own ++ switches, isShown = true)

  /** Reads `all` in their order, since what stands for a tag in one was made before, and gives the
    * texts among them.
    */
  def passages(all: Vector[Made], first: Int): Vector[HalfParsed] =
    all.foldLeft(Vector.empty[HalfParsed]): (before, made) =>
      made match
        case passage: Passage =>
          val from = before.lastOption.fold(first)(_.end)
          val whole = passage.expanded
          def read() =
            readText(whole.text, whole.pieces, from, _ => WithoutContents, passage.isShown)
          val one =
            if passage.isOfPage then read() else holders.apart(files.apart(web.apart(read())))
          htmlOfMade.put(passage, one.anchored.text): Unit
          before :+ one
        case gallery: Gallery =>
          val (html, unknown) = galleries.html(gallery, htmlOf(_: Made))
          htmlOfMade.put(gallery, html): Unit
          val problems = unknown.map(Problem.Kind.NoFile(_)) ++ holders.takeNotListed()
          problemsOfMade.put(gallery, problems): Unit
          before
        case map: ImageMap =>
          val html = imageMaps.html(map, htmlOf(_: Made))
          htmlOfMade.put(map, html.getOrElse(CoreTags.unsupported(map.written))): Unit
          val unknown = Option.when(html.isEmpty)(Problem.Kind.NoFile(map.file))
          problemsOfMade.put(map, unknown.toVector ++ holders.takeNotListed()): Unit
          before
        case timeline: Timeline =>
          val (html, problem) = timelines.html(timeline)
          htmlOfMade.put(timeline, html): Unit
          problemsOfMade.put(timeline, problem.toVector): Unit
          before
        case own: OwnMade =>
          val MadeHtml(html, problems) = own.html(writing)
          htmlOfMade.put(own, html): Unit
          problemsOfMade.put(own, problems ++ holders.takeNotListed()): Unit
          before
        case map: PageMap =>
          val words = htmlOf(Vector(map.words))
          val id = Option.when(map.isPrivate)(idsOfMaps.placeOf(map))
          maps.foreach(html => htmlOfMade.put(map, html.html(map, words, id)): Unit)
          before

  /** What puts the ids of the maps into the page, once every text of it is read: they are those of
    * the data with their titles, of which `finish` makes the whole HTML.
    */
  def mapIds(finish: String => String): String => String =
    idsOfMaps.known(title => finish(htmlOf(title)))

  /** `ofHeadings` gives the switches by which the contents box goes, by those of the text. */
  private def readText(
      text: String,
      parts: Vector[Piece],
      first: Int,
      ofHeadings: Set[String] => Set[String],
      isShown: Boolean
  ): HalfParsed =
    val places = Places(marks, text, parts, length)(tags.isRead)
    val filtered = filter.filtered(places.text, aside.all)
    val switched = switches.read(Rules.read(tables.read(filtered)))
    val withHeadings = Headings.read(switched.text)
    val linked = Quotes.inLines(internal.read(withHeadings, first))
    val whole = free.read(Protocols.bare(external.read(linked)))
    val anchored =
      HeadingAnchors(
        ofHeadings(switched.ids),
        Option.unless(switched.ids("noeditsection"))(EditLinks.Places(title)),
        marks.headingAt,
        holders.wordsWith(_)(aside.all),
        tags.formulas.named
      ).read(whole)
    HalfParsed(places, switched.ids, withHeadings, anchored, first, isShown)

private[html] object FirstSteps:

  /** The switches of a text that has no contents box. */
  private val WithoutContents = Set("toc")

  private val OfContents = Set("toc", "notoc")

  /** A text after the first steps. `withHeadings` is what its links were read in, the first of them
    * the page's one of number `first`.
    */
  final case class HalfParsed(
      places: Places,
      switches: Set[String],
      withHeadings: String,
      anchored: Anchored,
      first: Int,
      isShown: Boolean
  ):

    /** The number of the first link after this text. */
    def end: Int = first + Places.links(withHeadings)

    /** Those of `met` that stand in this text. */
    def problemsOf(met: Places.Links): Vector[Problem] = places.of(met, withHeadings, first)
