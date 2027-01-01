package ua.org.wikimedia.mediawiki4s.wikitext.expand.filter

import ua.org.wikimedia.mediawiki4s.wikitext.TagAttributes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Tag, TagPlace}

/** An attribute of a tag, its value without codes. */
final private[wikitext] case class Attribute(name: String, value: String)

/** Reads the attributes of a tag (`Sanitizer::decodeTagAttributes`). */
private[wikitext] object Attributes:

  /** Those of `tag`: what is written in it counts before what `#tag` gives. */
  def of(tag: Tag): Vector[Attribute] =
    val written = read(tag.attributeText)
    val names = written.map(_.name).toSet
    written ++ tag.attributes.map(Attribute(_, _)).filterNot(one => names(one.name))

  /** The value that `tag`, which stands at `place`, has for `name`, to be read as wikitext: the
    * tags in it are marks, so that none is read twice.
    */
  def wikitext(tag: Tag, place: TagPlace, name: String): Option[String] =
    of(tag.copy(attributes = place.attributes)).find(_.name == name).map(_.value)

  /** Those that `text` writes, as [[TagAttributes.read]] has them. */
  def read(text: String): Vector[Attribute] =
    TagAttributes
      .read(text): (from, until) =>
        TagAttributes.valueOf(text.substring(from, until))
      .map(Attribute(_, _))

  /** Whether `text` may be the name of an attribute. */
  def isName(text: String): Boolean = TagAttributes.isName(text)

  /** `text` with its Latin letters small, and no others. */
  def lowered(text: String): String = TagAttributes.lowered(text)
