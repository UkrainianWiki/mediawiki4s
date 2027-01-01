package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{LabeledSections, Tag, TagPlace}

/** `<section>` of LabeledSectionTransclusion, by its names in a wiki whose language is `language`:
  * it only names a part of the page, so it and what it holds show nothing.
  */
final private[html] class SectionTags(language: String) extends TagExtension:

  def names: Set[String] = LabeledSections.tags(language)

  def onPage(page: PageOfTags): TagsOnPage = new TagsOnPage:
    def read(tag: Tag, place: TagPlace): ReadTag = ReadTag(Vector.empty, Print.Source)
    def ask(): Unit = ()
