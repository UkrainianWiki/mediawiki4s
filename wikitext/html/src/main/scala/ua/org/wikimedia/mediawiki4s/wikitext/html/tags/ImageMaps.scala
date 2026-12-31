package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.title.FileName
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.CoreTags
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Part
import ua.org.wikimedia.mediawiki4s.wikitext.html.files.{ImageMap, ImageMapHtml}

/** `<imagemap>` on the wiki `site`. */
final private[html] class ImageMaps(site: ExpansionSite) extends TagExtension:
  import ImageMaps.*

  private val titles = Titles.of(site)
  private val protocols = site.syntax.words.protocols.toSet

  def names: Set[String] = Set("imagemap")

  def onPage(page: PageOfTags): TagsOnPage = new TagsOnPage:

    private val reader =
      ImageMap.Reader(titles, protocols, page.message(ImageMapMessages.Places))

    def read(tag: Tag, place: TagPlace): ReadTag =
      ReadTag(tag.content.fold(Vector.empty)(parts(tag, _)), Print.Source)

    private def parts(tag: Tag, text: String): Vector[Part] =
      page.holdBeside(text.length.toLong)
      reader.read(text) match
        case None =>
          val inside = page.apart(tag, page.message(ImageMapMessages.NoImage))
          Vector(
            Part.Html(ImageMapHtml.Opening),
            Part.Of(inside),
            Part.Html(ImageMapHtml.Closing)
          )
        case Some(lines) =>
          val options = lines.options.map: written =>
            val one = page.text(tag, written)
            page.holdBeside(one.expanded.text.length.toLong)
            one
          val areas = lines.areas.left
            .map(fault => page.apart(tag, page.message(fault.key, fault.value)))
          // Whether it is needed is known only when the files are.
          val noPicture = page.apart(
            tag,
            page
              .ofSite(ImageMapMessages.InvalidImage)
              .getOrElse(ImageMapMessages.English(ImageMapMessages.InvalidImage))
          )
          val map = ImageMap(lines.title, options, areas, noPicture, page.source(tag))
          Vector(page.keep(Shown(map, site)))

    def ask(): Unit = ()

private object ImageMaps:

  final class Shown(map: ImageMap, site: ExpansionSite) extends OwnMade:

    def files(writing: PageWriting): Vector[FileName] = writer(writing).filesOf(map)

    def html(writing: PageWriting): MadeHtml =
      writer(writing).html(map, one => writing.html(Vector(Part.Of(one)))) match
        case Some(html) => MadeHtml(html, Vector.empty)
        case None       =>
          MadeHtml(CoreTags.unsupported(map.written), Vector(Problem.Kind.NoFile(map.file)))

    private def writer(writing: PageWriting): ImageMapHtml =
      ImageMapHtml(
        writing.pictures,
        writing.titles,
        site.general,
        writing.links,
        writing.holders,
        writing.web,
        writing.unmarked
      )
