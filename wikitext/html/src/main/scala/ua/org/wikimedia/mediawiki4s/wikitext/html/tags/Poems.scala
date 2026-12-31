package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{AttributeFilter, Attributes}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Tag, TagPlace}
import ua.org.wikimedia.mediawiki4s.wikitext.html.Poem

/** `<poem>`, on a wiki whose links begin with `protocols`. */
final private[html] class Poems(protocols: Vector[String]) extends TagExtension:

  private val filter = AttributeFilter(protocols)

  def names: Set[String] = Set("poem")

  def onPage(page: PageOfTags): TagsOnPage = new TagsOnPage:

    def read(tag: Tag, place: TagPlace): ReadTag =
      val lineBreak = page.item("<br />")
      val text = tag.content.getOrElse("")
      // Before the lines are made: they may be many times as long as the text.
      val length = Poem.mostLength(text, lineBreak)
      page.holdBeside(length)
      val expanded = place.expanded(Poem.lines(text, lineBreak), _ => Some(tag))
      page.holdBeside((expanded.text.length - length).max(0L))
      val inside = page.keep(expanded)
      val attributes = Attributes.of(tag.copy(attributes = place.attributes))
      val isCompact = attributes.exists(_.name == Poem.Compact)
      val poem = Poem(inside, filter.allowed(attributes, "div"), isCompact, lineBreak)
      // It shows what its template was given, so its source does not tell it.
      ReadTag(Vector(page.keep(poem)), Print.Shown(poem.around(""), inside))

    def ask(): Unit = ()
