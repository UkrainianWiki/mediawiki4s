package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.title.FileName
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.MapRules
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Part
import ua.org.wikimedia.mediawiki4s.wikitext.html.maps.*

/** `<mapframe>` and `<maplink>` on the wiki `site`. */
final private[html] class Maps(site: ExpansionSite, rules: MapRules) extends TagExtension:
  import Maps.*

  def names: Set[String] = MapTags.Names

  def onPage(page: PageOfTags): TagsOnPage = new TagsOnPage:

    private val reader = MapTags(page, site, rules)
    private val html = MapHtml(rules, site.general, page.facts.title, page.facts.revision)

    /** The last number of the markers, by the names that they ask by. */
    private val counters = page.cell(Map.empty[String, Int])

    def read(tag: Tag, place: TagPlace): ReadTag = reader.read(tag, place) match
      case Left(MapFault(errors, titles)) =>
        titles.foreach(page.inPlace(tag, place, _))
        // The wiki lists there each rule that the data do not follow.
        if errors.contains(MapError.NotGeoJson) then page.tell(Problem.Kind.MapErrors)
        ReadTag(reader.told(errors, tag)(text => Part.Of(page.apart(tag, text))), Print.Source)
      case Right((arguments, data)) =>
        val titles = data.titles.map(page.inPlace(tag, place, _))
        // The maps in the titles are counted before.
        val (numbered, counted, marker) = data.numbered(counters.value)
        counters.set(counted)
        val map = reader.map(arguments, numbered, titles, marker)(page.inPlace(tag, place, _))
        // Markers that are counted make two maps differ that are written the same.
        ReadTag(Vector(page.keep(Shown(map, html))), Print.SourceAnd(() => map.data.id))

    def ask(): Unit = ()

private object Maps:

  final class Shown(map: PageMap, writer: MapHtml) extends OwnMade:

    def files(writing: PageWriting): Vector[FileName] = Vector.empty

    def html(writing: PageWriting): MadeHtml =
      val words = writing.html(Vector(map.words))
      val id = Option.when(map.isPrivate):
        // What each id begins with stays outside: an attribute may have a code for it.
        val place = writing.whenWhole.place(
          MapData.HashLength,
          whole => map.data.withTitles(map.titles.map(whole)).id.stripPrefix(MapData.IdBeginning)
        )
        s"${MapData.IdBeginning}$place"
      MadeHtml(writer.html(map, words, id), Vector.empty)
