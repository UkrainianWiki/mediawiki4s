package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.Php

import EntityTables.{field, textIn}

/** The value of a statement. */
private[wikidata] enum DataValue(val kind: String):
  case Text(value: String) extends DataValue("string")
  case InLanguage(value: String, language: String) extends DataValue("monolingualtext")

  /** `id` is `None` for one that has no id here, such as a lexeme. */
  case Entity(id: Option[EntityId]) extends DataValue("wikibase-entityid")
  case Time(value: String, precision: Int) extends DataValue("time")

  /** `written` is the amount with all its digits; `unit` is an address, or `1`. */
  case Quantity(
      amount: BigDecimal,
      written: String,
      bounds: Option[QuantityText.Bounds],
      unit: String
  ) extends DataValue("quantity")

  /** `globe` is the address of the item of a planet or a moon. */
  case Place(latitude: Double, longitude: Double, precision: Option[Double], globe: String)
      extends DataValue("globecoordinate")

  /** What Wikibase does not take for a value. */
  case Broken extends DataValue("bad")

private[wikidata] object DataValue:

  /** `value` as JSON has it: `{"value", "type"}`. */
  def of(value: Php): DataValue =
    val inside = field(value, "value").getOrElse(Php.Null)
    val read = textIn(value, "type").flatMap:
      case "string"            => EntityTables.textOf(inside).map(Text(_))
      case "monolingualtext"   => inLanguage(inside)
      case "wikibase-entityid" => Some(Entity(idIn(inside)))
      case "time"              => time(inside)
      case "quantity"          => quantity(inside)
      case "globecoordinate"   => place(inside)
      case _                   => None
    read.getOrElse(Broken)

  private def inLanguage(value: Php): Option[DataValue] =
    for
      text <- textIn(value, "text")
      language <- textIn(value, "language")
    yield InLanguage(text, language)

  /** Values that were kept long ago have only the number. */
  private def idIn(value: Php): Option[EntityId] =
    val written = textIn(value, "id").orElse:
      for
        number <- number(value, "numeric-id")
        letter <- textIn(value, "entity-type").collect:
          case "item"     => "Q"
          case "property" => "P"
      yield s"$letter${number.toLong}"
    written.flatMap(EntityId.parse)

  private def number(value: Php, name: String): Option[Double] = field(value, name).collect:
    case Php.Whole(number) => number.toDouble
    case Php.Real(number)  => number

  private def time(value: Php): Option[DataValue] =
    for
      written <- textIn(value, "time")
      precision <- number(value, "precision").map(_.toInt)
      if Precisions.contains(precision)
      time <- written match
        case Stamp(sign, year, month, day, hour, minute, second)
            if month.toInt <= Months && day.toInt <= Days && hour.toInt < Hours &&
              minute.toInt < Sixty && second.toInt <= Sixty + 1 &&
              !(month.toInt == 0 && day.toInt > 0) =>
          val short = year.dropWhile(_ == '0')
          val padded = "0" * (YearDigits - short.length) + short
          Some(s"$sign$padded-$month-${day}T$hour:$minute:${second}Z")
        case _ => None
    yield Time(time, precision)

  private def quantity(value: Php): Option[DataValue] =
    def bound(name: String) = field(value, name) match
      case None        => Some(None)
      case Some(found) => EntityTables.textOf(found).flatMap(decimal).map(Some(_))
    for
      written <- textIn(value, "amount")
      amount <- decimal(written)
      unit <- textIn(value, "unit")
      lower <- bound("lowerBound")
      upper <- bound("upperBound")
      bounds = lower.zip(upper).map(QuantityText.Bounds(_, _))
      if lower.isDefined == upper.isDefined
      if bounds.forall(bounds => bounds.lower <= amount && amount <= bounds.upper)
    yield
      val digits = written.trim.stripPrefix("+")
      Quantity(amount, if amount.signum == 0 then digits.stripPrefix("-") else digits, bounds, unit)

  /** A decimal number as Wikibase takes it (`DecimalValue.php`). */
  private def decimal(text: String): Option[BigDecimal] =
    val signed = text.trim
    Option.when(signed.length < MostLetters && Decimal.matches(signed))(BigDecimal.exact(signed))

  private def place(value: Php): Option[DataValue] =
    def isAngle(number: Double) = math.abs(number) <= Circle
    for
      latitude <- number(value, "latitude")
      longitude <- number(value, "longitude")
      precision = number(value, "precision")
      if isAngle(latitude) && isAngle(longitude) && precision.forall(isAngle)
    yield Place(latitude, longitude, precision, textIn(value, "globe").getOrElse(Earth))

  private val Stamp = """([-+])(\d{1,16})-(\d\d)-(\d\d)T(\d\d):(\d\d):(\d\d)Z""".r
  private val Decimal = """[-+]?([1-9]\d*|\d)(\.\d+)?""".r
  private val Precisions = 0 to 14
  private val Months = 12
  private val Days = 31
  private val Hours = 24
  private val Sixty = 60
  private val YearDigits = 4
  private val MostLetters = 128
  private val Circle = 360.0

  /** The globe of a place that has none. */
  val Earth: String = "http://www.wikidata.org/entity/Q2"

/** What a statement or a part of one tells about a property. */
private[wikidata] enum Snak:
  case Known(property: EntityId, datatype: Option[String], value: DataValue)
  case Unknown
  case Nothing

private[wikidata] object Snak:

  /** `None` for what is no snak. */
  def of(value: Php): Option[Snak] =
    for
      property <- textIn(value, "property").flatMap(EntityId.parse)
      if property.isProperty
      kind <- textIn(value, "snaktype")
      snak <- kind match
        case "value" =>
          field(value, "datavalue").map: data =>
            Known(property, textIn(value, "datatype"), DataValue.of(data))
        case "somevalue" => Some(Unknown)
        case "novalue"   => Some(Nothing)
        case _           => None
    yield snak
