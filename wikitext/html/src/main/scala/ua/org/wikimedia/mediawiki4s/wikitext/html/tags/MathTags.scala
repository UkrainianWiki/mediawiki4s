package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.AttributeFilter
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Tag, TagPlace}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageRules
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Part
import ua.org.wikimedia.mediawiki4s.wikitext.html.math.FormulaTags

/** `<math>`, `<chem>` and `<ce>` in the mode that `rules` tells. Links in attributes begin with one
  * of `protocols`.
  */
final private[html] class MathTags(rules: PageRules, protocols: Vector[String])
    extends TagExtension:

  private val filter = AttributeFilter(protocols)

  def names: Set[String] = FormulaTags.Names

  def onPage(page: PageOfTags): TagsOnPage = new TagsOnPage:
    private val reader = FormulaTags(page, rules.formulas, filter)

    def read(tag: Tag, place: TagPlace): ReadTag =
      ReadTag(Vector(Part.Html(reader.read(tag))), Print.Source)

    def ask(): Unit = ()

    override def scripts: Vector[String] = reader.scripts
