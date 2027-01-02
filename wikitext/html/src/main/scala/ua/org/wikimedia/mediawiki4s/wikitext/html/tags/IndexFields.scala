package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import scala.collection.immutable.VectorMap

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Php, PhpJson, PhpNumber}

/** A field that the index pages of a wiki have (`CustomIndexField`).
  *
  * @param default
  *   what it has where an index page says nothing
  * @param isOfHeader
  *   whether the header of a work gets it
  * @param data
  *   what it is to the extension: `toc` for the table of contents
  */
final private[html] case class IndexField(
    name: String,
    default: String,
    isOfHeader: Boolean,
    data: Option[String]
)

/** The fields that the index pages of a wiki have, in their order.
  */
final private[html] class IndexFields(val all: Vector[IndexField]):
  import IndexFields.*

  /** Those of the header of a work, each in lower case and with what the index page with the fields
    * `written` has for it. One may come twice.
    */
  def ofHeader(written: VectorMap[String, String]): Vector[(String, String)] =
    val values = inLowerCase(written)
    all.filter(_.isOfHeader).map(field => Attributes.lowered(field.name) -> valueOf(field, values))

  /** The table of contents, `None` on a wiki whose index pages have no field for it. */
  def contents(written: VectorMap[String, String]): Option[String] =
    all.find(_.data.contains(Contents)).map(valueOf(_, inLowerCase(written)))

private[html] object IndexFields:

  private val Contents = "toc"

  /** These are always there, also in a wiki that does not name them. */
  private val Header = "Header"
  private val Footer = "Footer"

  /** Those that go to the header whatever the wiki says of them. */
  private val AlwaysOfHeader = Set("header", "footer", "css", "width")

  /** What the wiki's page with the fields says in JSON (`FormatJson::decode`). From one that cannot
    * be read there are none but the two that are always there, with the values `above` and `below`.
    */
  def ofJson(text: String, above: String, below: String): IndexFields =
    val named = PhpJson.read(text) match
      case Right(PhpJson.Record(fields)) => fields.toVector
      case Right(PhpJson.Items(items))   =>
        items.zipWithIndex.map((field, place) => place.toString -> field)
      case _ => Vector.empty
    val read = named.map: (name, field) =>
      val has = field match
        case PhpJson.Record(all) => all.get
        case _                   => (_: String) => None
      IndexField(
        name,
        has("default").fold("")(written),
        has("header").exists(isTrue),
        has("data").map(one => Attributes.lowered(written(one))).filter(_.nonEmpty)
      )
    whole(read, above, below)

  /** What the wiki's messages say: `fields` names one in each line, before a `|`, and `ofHeader`
    * those of the header, with a blank between two.
    */
  def ofMessages(fields: String, ofHeader: String, above: String, below: String): IndexFields =
    def defaultOf(name: String) =
      if name == Header then above else if name == Footer then below else ""
    val named = fields.split("\n", -1).toVector.map(_.takeWhile(_ != '|')).distinct
    val wanted = ofHeader.split(" ", -1).toVector.distinct
    val known = named.map(name => IndexField(name, defaultOf(name), wanted.contains(name), None))
    val more = wanted.diff(named).map(IndexField(_, "", isOfHeader = true, None))
    whole(known ++ more, above, below)

  private def whole(fields: Vector[IndexField], above: String, below: String): IndexFields =
    val more = Vector(Header -> above, Footer -> below).collect:
      case (name, text) if !fields.exists(_.name == name) =>
        IndexField(name, text, isOfHeader = true, None)
    IndexFields:
      (fields ++ more).map: field =>
        if AlwaysOfHeader(Attributes.lowered(field.name)) then field.copy(isOfHeader = true)
        else field

  private def inLowerCase(written: VectorMap[String, String]): Map[String, String] =
    written.map((name, value) => Attributes.lowered(name) -> value)

  private def valueOf(field: IndexField, values: Map[String, String]): String =
    val value = values.get(Attributes.lowered(field.name)).fold("")(Php.trimmed)
    if value.isEmpty then field.default else value

  /** A value as PHP makes a text of it. */
  private def written(value: PhpJson): String = value match
    case PhpJson.Text(text)                   => text
    case PhpJson.Whole(number)                => number.toString
    case PhpJson.Real(number)                 => PhpNumber.exact(number)
    case PhpJson.Bool(is)                     => if is then "1" else ""
    case PhpJson.Null                         => ""
    case _: PhpJson.Items | _: PhpJson.Record => "Array"

  /** `filter_var` with `FILTER_VALIDATE_BOOLEAN`. */
  private def isTrue(value: PhpJson): Boolean = value match
    case _: PhpJson.Items | _: PhpJson.Record => false
    case other => Yes(Attributes.lowered(Php.trimmed(written(other))))

  private val Yes = Set("1", "true", "on", "yes")
