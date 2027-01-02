package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExpansionSite, PageSource}
import ua.org.wikimedia.mediawiki4s.wikitext.html.{PageRules, PageTags}

/** The extensions whose tags the renderer knows only by [[TagExtension]]. */
private[html] object Extensions:

  /** Those of the wiki `site`, whose pages `source` knows. A new one is a line here. */
  def of(site: ExpansionSite, rules: PageRules, source: PageSource): Vector[TagExtension] =
    val protocols = site.syntax.words.protocols
    Vector(
      Poems(protocols),
      TimelineTags(source, rules.files, protocols),
      ImageMaps(site),
      MathTags(rules, protocols),
      HighlightTags(protocols),
      SectionTags(site.general.lang)
    ) ++
      rules.maps.map(Maps(site, _)) ++
      PagesTags.of(site)

  /** `all`, when each name is in lower case and of one of them alone, and of no tag that the
    * renderer reads itself.
    */
  def checked(all: Vector[TagExtension]): Vector[TagExtension] =
    val names = all.flatMap(_.names.toVector)
    val twice = names.diff(names.distinct) ++ names.filter(PageTags.OwnNames)
    require(twice.isEmpty, s"tags of more than one extension: ${twice.mkString(", ")}")
    val wrong = names.filter(name => Attributes.lowered(name) != name)
    require(wrong.isEmpty, s"names not in lower case: ${wrong.mkString(", ")}")
    all
