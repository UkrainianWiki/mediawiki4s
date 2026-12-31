package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.wikitext.expand.ExpansionSite
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags

/** The extensions whose tags the renderer knows only by [[TagExtension]]. */
private[html] object Extensions:

  /** Those of the wiki `site`. */
  def of(site: ExpansionSite): Vector[TagExtension] =
    Vector(Poems(site.syntax.words.protocols))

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
