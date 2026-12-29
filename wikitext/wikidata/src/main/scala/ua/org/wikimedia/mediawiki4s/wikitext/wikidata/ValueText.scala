package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import ua.org.wikimedia.mediawiki4s.id.EntityId
<<<<<<< HEAD
import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
=======
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, Protocols, ScriptPage, Unsupported}
>>>>>>> origin/main

import EntityReads.Labels
import ValueText.*

/** Writes the values of statements as text for a page (`WikibaseValueFormatterBuilders.php`,
  * `OutputFormatSnakFormatterFactory.php`).
<<<<<<< HEAD
  *
  * @param ready
  *   makes a value with links ready for who takes it: a module gets it with its calls expanded and
  *   its tags read
  */
private[wikidata] final class ValueText(
    page: ScriptPage,
    reads: EntityReads,
    hasMaps: Boolean,
    ready: String => String
):
=======
  */
private[wikidata] final class ValueText(page: ScriptPage, reads: EntityReads):
>>>>>>> origin/main

  private lazy val language = page.language(reads.language)
  private lazy val protocols = Protocols(page.site.syntax.words.protocols)

<<<<<<< HEAD
  /** One value in `form`. As plain text a page shows it as it is, but an address, which is
    * wikitext, as there.
    */
  def written(snak: Snak, form: Form): String = form match
    case Form.Plain => plain(snak)
    case Form.Rich  => ready(inSpan(rich(snak)))

  /** Those of `texts` that are not empty, as a list. */
  def list(texts: Vector[String], form: Form): String =
    val all = texts.filter(_.nonEmpty).mkString(message("comma-separator"))
    if form == Form.Rich then inSpan(all) else all

  private def inSpan(text: String): String = if text.isEmpty then "" else s"<span>$text</span>"

  private def plain(snak: Snak): String = snak match
    case known: Snak.Known =>
      typeOf(known) match
        case Right("url")  => text(known.value)
        case Right(_)      => escaped(text(known.value))
        case Left(warning) => escaped(warned(text(known.value), s"($warning)"))
    case _ => escaped(withoutValue(snak))

  private def rich(snak: Snak): String = snak match
    case known: Snak.Known =>
      typeOf(known) match
        case Right(kind)   => linked(known, kind)
        case Left(warning) =>
          warned(linked(known.value), s"""<span class="error wb-format-error">$warning</span>""")
    case _ => withoutValue(snak)

  private def withoutValue(snak: Snak): String =
    val kind = if snak == Snak.Unknown then "somevalue" else "novalue"
    message(s"wikibase-snakview-snaktypeselector-$kind")

  /** The type of the property, or why the value is not of it. */
  private def typeOf(snak: Snak.Known): Either[String, String] =
    snak.datatype.orElse(datatypeOf(snak.property)) match
      case None =>
        Left(message("wikibase-snakformatter-property-not-found", snak.property.value))
      case Some(kind) =>
        val expected = Kinds.getOrElse(kind, throw Unsupported(Kind.NoValueType(kind)))
        val found = snak.value.kind
        if snak.value == DataValue.Broken then Left(message("wikibase-undeserializable-value"))
        else if found != expected then
          Left(message("wikibase-snakformatter-valuetype-mismatch", found, expected))
        else Right(kind)

  private def warned(value: String, warning: String): String =
    if value.isEmpty then warning else s"$value $warning"
=======
  /** One value so that a page shows it as it is; an address alone is wikitext, as there. */
  def plain(snak: Snak): String = snak match
    case Snak.Unknown                          => escaped(message(s"$SnakKind-somevalue"))
    case Snak.Nothing                          => escaped(message(s"$SnakKind-novalue"))
    case Snak.Known(property, datatype, value) =>
      datatype.orElse(datatypeOf(property)) match
        case None       => escaped(warned(value, "property-not-found", property.value))
        case Some(kind) =>
          val expected = Kinds.getOrElse(kind, throw Unsupported(Kind.NoValueType(kind)))
          if value == DataValue.Broken then
            val unreadable = message("wikibase-undeserializable-value")
            escaped(s"$unreadable ($unreadable)")
          else if value.kind != expected then
            escaped(warned(value, "valuetype-mismatch", value.kind, expected))
          else if kind == "url" then text(value)
          else escaped(text(value))

  /** Those of `texts` that are not empty, as a list. */
  def list(texts: Vector[String]): String =
    texts.filter(_.nonEmpty).mkString(message("comma-separator"))
>>>>>>> origin/main

  private def datatypeOf(property: EntityId): Option[String] =
    reads.whole(property).flatMap(EntityTables.textIn(_, "datatype"))

  private def escaped(text: String): String = Escaping.wikitext(text, protocols)

  private def message(key: String, values: String*): String = page.notice(key, values*)

<<<<<<< HEAD
  // With links

  private def linked(snak: Snak.Known, kind: String): String = snak.value match
    case DataValue.Text(text) =>
      kind match
        case "url"                        => text
        case "math"                       => s"<math>$text</math>"
        case "musical-notation"           => s"<score>$text</score>"
        case "commonsMedia"               => picture(text)
        case "geo-shape" | "tabular-data" =>
          s"[${Urls.ofPage(s"$Commons$text")} ${escaped(text)}]"
        case "external-id" => identifier(snak.property, text)
        case _             => escaped(text)
    case value => linked(value)

  private def linked(value: DataValue): String = value match
    case DataValue.InLanguage(text, language) =>
      s"""<span lang="${escaped(language)}">${escaped(text)}</span>"""
    case DataValue.Entity(Some(id))                                          => linkTo(id)
    case place: DataValue.Place if hasMaps && place.globe == DataValue.Earth => onMap(place)
    case _                                                                   => escaped(text(value))

  /** The page of an item here by its label. */
  private def linkTo(id: EntityId): String =
    val label = reads.term(id, Labels).map((label, _) => escaped(label)).filter(_.nonEmpty)
    reads.uses(id, "T")
    val name = if id.isProperty then None else reads.pageOf(id).flatMap(page.titles.read)
    name match
      case Some(name) => s"[[${full(name)}${label.fold("")("|" + _)}]]"
      case None       => label.getOrElse(id.value)

  private def picture(name: String): String = page.titles
    .read(name, Namespace.File)
    .fold(escaped(name))(file => s"[[${full(file)}|frameless]]")

  private def full(title: Title): String =
    page.titles.pageTitle(title).value + title.fragment.fold("")("#" + _)

  /** With the address that the property has for its identifiers, if that is one for the web
    * (`PropertyInfoSnakUrlExpander.php`).
    */
  private def identifier(property: EntityId, id: String): String =
    val address = reads
      .whole(property)
      .flatMap(EntityTables.mainSnaks(_, AddressOfIdentifiers, None).headOption)
      .flatMap(Snak.of)
      .collect { case Snak.Known(_, _, DataValue.Text(pattern)) => pattern }
      .map(_.replace("$1", Urls.percent(id, "-_.~/")))
      .filter(OnWeb.matches)
    address.fold(escaped(id))(address => s"[${inLink(address)} ${escaped(id)}]")

  /** An address without what would end it in a link. */
  private def inLink(address: String): String = address.flatMap: char =>
    if "[]<>' \r\n\t".indexOf(char.toInt) >= 0 then Urls.percent(char.toString, "")
    else char.toString

  private def onMap(place: DataValue.Place): String =
    import place.{latitude, longitude}
    val point = s"[${PhpNumber.exact(longitude)},${PhpNumber.exact(latitude)}]"
    s"""<maplink latitude="${PhpNumber.text(latitude)}" longitude="${PhpNumber.text(
        longitude
      )}">""" +
      s"""{"type":"Feature","geometry":{"type":"Point","coordinates":$point}}</maplink>"""

  // As text
=======
  private def warned(value: DataValue, key: String, values: String*): String =
    val warning = s"(${message(s"wikibase-snakformatter-$key", values*)})"
    Vector(text(value), warning).filter(_.nonEmpty).mkString(" ")
>>>>>>> origin/main

  private def text(value: DataValue): String = value match
    case DataValue.Text(text)            => text
    case DataValue.InLanguage(text, _)   => text
    case DataValue.Entity(Some(id))      => named(id)
    case DataValue.Entity(None)          => throw Unsupported(Kind.NoValueType(value.kind))
    case DataValue.Time(time, precision) => TimeText.of(time, precision, DateWords)
    case DataValue.Place(latitude, longitude, precision, _) =>
      CoordinateText.of(latitude, longitude, precision)
    case DataValue.Quantity(amount, written, bounds, unit) =>
      val number = QuantityText.of(amount, written, bounds, localised)
      unitText(unit).fold(number)(unit => s"$number $unit")
    case DataValue.Broken => message("wikibase-undeserializable-value")

  private def named(id: EntityId): String =
    reads.term(id, Labels).fold(id.value)((label, _) => label)

  /** A unit is an item of Wikidata, by its address. */
  private def unitText(unit: String): Option[String] =
    if unit.isEmpty || unit == "1" then None
    else
      Option
        .when(unit.startsWith(Concepts))(unit.stripPrefix(Concepts))
        .flatMap(EntityId.parse) match
        case Some(id) =>
          val name = named(id)
          Option.unless(id.value == One)(name)
        case None => Some(unit)

  /** `number` in the wiki's language, unless it would lose digits by that. */
  private def localised(number: String): String =
    val written = language.number(number, isGrouped = true)
    if language.read(written) == number then written else number

  private object DateWords extends TimeText.Words:
    def message(key: String, year: String): String =
      ValueText.this.message(s"wikibase-time-precision-$key", year)
    def month(number: Int): String = language.month(number)
    def day(number: Int, month: Int): String = language.day(number, month)

private[wikidata] object ValueText:

<<<<<<< HEAD
  /** Plain text, or wikitext with links and pictures. */
  enum Form:
    case Plain, Rich

  /** Where the maps and tables of Commons are. */
  private val Commons = "https://commons.wikimedia.org/wiki/"

  /** The property that has the address of identifiers, with `$1` for one. */
  private val AddressOfIdentifiers = "P1630"

  /** What PHP takes for an address with a scheme that may be in a link: up to five digits after the
    * first `:` are a port to it.
    */
  private val OnWeb = "(?is)(?:https?:(?://[^/?#]|(?!//)).*|tel:.+)(?<!^\\w{3,5}:\\d{1,5})".r
=======
  private val SnakKind = "wikibase-snakview-snaktypeselector"
>>>>>>> origin/main

  /** What the addresses of units begin with. */
  private val Concepts = "http://www.wikidata.org/entity/"

  /** The unit of what is only counted. */
  private val One = "Q199"

  /** The kind of value that each type of property has. */
  private val Kinds: Map[String, String] = Map(
    "wikibase-item" -> "wikibase-entityid",
    "wikibase-property" -> "wikibase-entityid",
    "monolingualtext" -> "monolingualtext",
    "quantity" -> "quantity",
    "time" -> "time",
    "globe-coordinate" -> "globecoordinate"
  ) ++ Vector(
    "string",
    "external-id",
    "url",
    "commonsMedia",
    "geo-shape",
    "tabular-data",
    "math",
    "musical-notation"
  ).map(_ -> "string")
