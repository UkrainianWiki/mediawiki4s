package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A section of a parsed text (`action=parse`), as `prop=tocdata` and `prop=sections` tell it, each
  * with keys of its own (Parsoid's `SectionMetadata`).
  *
  * @param level
  *   the level of its heading, 2 for `== A ==`; [[ParsedSection.NoLevel]] when it is not told
  * @param tocLevel
  *   how deep it stands in the table of contents, from 1
  * @param line
  *   the heading, HTML
  * @param number
  *   its number in the table of contents, such as `1.2`; `None` when it has none
  * @param index
  *   what the parameter `section` takes for it, such as `3`, or `T-1` for a section of a template;
  *   `None` for a heading that cannot be edited by itself
  * @param fromTitle
  *   the page whose text has the heading, the parsed one or a template
  * @param offset
  *   where the heading begins in the wikitext, in code points; `None` for one that is not of the
  *   text itself
  * @param anchor
  *   the id of the heading in the HTML
  * @param linkAnchor
  *   what an address has after the `#` for it; before MediaWiki 1.40, which does not tell it, the
  *   [[anchor]]
  */
final case class ParsedSection(
    level: Int,
    tocLevel: Int,
    line: String,
    number: Option[String],
    index: Option[String],
    fromTitle: Option[PageTitle],
    offset: Option[Int],
    anchor: String,
    linkAnchor: String
)

object ParsedSection:

  /** The [[ParsedSection.level]] of a section that an extension made without telling it. */
  val NoLevel: Int = -1

  /** The sections of `prop=tocdata`, which leaves out what says nothing; none for `null`, a text
    * without a table of contents.
    */
  private[mediawiki4s] def ofContents(value: ujson.Value): Vector[ParsedSection] =
    value.objOpt.fold(Vector.empty)(contents => sections(contents("sections"), InContents))

  /** The sections of `prop=sections`, in which `false`, `null` and an empty text say nothing. */
  private[mediawiki4s] def ofSections(value: ujson.Value): Vector[ParsedSection] =
    sections(value, InSections)

  /** The keys whose names or forms the two props do not share. */
  final private case class Keys(
      level: String,
      tocLevel: String,
      fromTitle: DeclaredKey[PageTitle],
      offset: String
  )

  private val ContentsTitleKey = DeclaredKey[PageTitle]("tocdata.sections[].fromTitle")
  private val SectionsTitleKey = DeclaredKey[PageTitle]("sections[].fromtitle")

  private val InContents = Keys("hLevel", "tocLevel", ContentsTitleKey, "codepointOffset")
  private val InSections = Keys("level", "toclevel", SectionsTitleKey, "byteoffset")

  /** The keys read, at their places in the answer of `action=parse`. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] =
    Vector(ContentsTitleKey, SectionsTitleKey)

  private def sections(value: ujson.Value, keys: Keys): Vector[ParsedSection] =
    value.arr.iterator.map(one => section(ujson.Obj(one.obj), keys)).toVector

  private def section(obj: ujson.Obj, keys: Keys): ParsedSection =
    def text(key: String) = obj.value.get(key).flatMap(_.strOpt).filter(_.nonEmpty)
    def number(key: String) = obj.value.get(key).flatMap(_.numOpt).map(_.toInt)
    val anchor = text("anchor").getOrElse("")
    ParsedSection(
      // a number in `tocdata`, a text in `sections`
      level = number(keys.level).orElse(text(keys.level).map(_.toInt)).getOrElse(NoLevel),
      tocLevel = number(keys.tocLevel).getOrElse(0),
      line = text("line").getOrElse(""),
      number = text("number"),
      index = text("index"),
      fromTitle = text(keys.fromTitle.key).flatMap(_ => keys.fromTitle.optional(obj)),
      offset = number(keys.offset),
      anchor = anchor,
      linkAnchor = text("linkAnchor").getOrElse(anchor)
    )
