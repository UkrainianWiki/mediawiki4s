package ua.org.wikimedia.mediawiki4s.wikibase.model

import ua.org.wikimedia.mediawiki4s.id.EntityId

/** How much a statement is to be believed, as its editors ranked it. */
enum Rank:
  case Preferred, Normal, Deprecated

/** The value of a statement or of a qualifier. */
enum StatementValue:

  /** An item or a property. */
  case Item(id: EntityId)

  /** A time as Wikibase writes it, `+1956-11-25T00:00:00Z`, with its precision ([[TimePrecision]])
    * and the URL of its calendar's item. The month and the day are `00` where the precision is
    * coarser. [[Statements.year]] reads the year.
    */
  case Time(time: String, precision: Int, calendar: String)

  /** A string, an external id, a URL or the name of a file on Commons. */
  case Text(value: String)

  /** A value of another type, by the name of its `datavalue.type` (`quantity`, `monolingualtext`,
    * `globecoordinate`); also `wikibase-entityid` for an entity that has no [[EntityId]] (a
    * lexeme).
    */
  case Other(datatype: String)

  /** The statement says that there is no value. */
  case NoValue

  /** The statement says that there is a value, which is not known. */
  case SomeValue

/** One statement of an entity: its references and its id are not read. */
final case class Statement(
    property: EntityId,
    value: StatementValue,
    rank: Rank,
    qualifiers: Map[EntityId, Vector[StatementValue]]
)

/** The precisions of a time from a century to a day; Wikibase has coarser ones, below [[Century]].
  */
object TimePrecision:
  val Century: Int = 7
  val Decade: Int = 8
  val Year: Int = 9
  val Month: Int = 10
  val Day: Int = 11

/** Claims that are not statements as Wikibase sends them: `property` is the key under which they
  * stand (for an unreadable qualifier, the property of its claim, the qualifier's named in
  * `reason`), empty when the claims as a whole are not an object.
  */
final case class StatementsError(property: String, reason: String)

/** Reads the statements of an entity from the `claims` of `wbgetentities` (`formatversion=2`), as
  * `WbGetEntities.claims` gives them.
  */
object Statements:

  /** The statements by property, each property's in the wiki's order. The first claim that cannot
    * be read fails the whole entity.
    */
  def read(claims: ujson.Value): Either[StatementsError, Map[EntityId, Vector[Statement]]] =
    byProperty(claims, "claims", statement).left.map { case Failure(property, reason) =>
      StatementsError(property, reason)
    }

  /** The preferred statements if there are any, else the normal ones; never a deprecated one. Give
    * it the statements of one property.
    */
  def best(all: Vector[Statement]): Vector[Statement] =
    val preferred = all.filter(_.rank == Rank.Preferred)
    if preferred.nonEmpty then preferred else all.filter(_.rank == Rank.Normal)

  extension (time: StatementValue.Time)
    /** The year, negative before the common era, as written in the time's own calendar; `None` when
      * the precision is coarser than [[TimePrecision.Year]] or the time cannot be read.
      */
    def year: Option[Int] = time.time match
      case WrittenYear(sign, digits) if time.precision >= TimePrecision.Year =>
        digits.toIntOption.map(number => if sign == "-" then -number else number)
      case _ => None

  private val WrittenYear = "([+-])([0-9]+)-.*".r

  private final case class Failure(property: String, reason: String)

  /** An object of arrays by property id, as claims and qualifiers both are. PHP writes an empty one
    * as an empty array.
    */
  private def byProperty[A](
      json: ujson.Value,
      name: String,
      one: (EntityId, ujson.Value) => Either[Failure, A]
  ): Either[Failure, Map[EntityId, Vector[A]]] = json match
    case ujson.Obj(properties) =>
      all(properties.toVector) { (key, list) =>
        for
          property <- EntityId
            .parse(key)
            .filter(_.isProperty)
            .toRight(Failure(key, "not a property id"))
          elements <- list.arrOpt.toRight(Failure(key, "not an array"))
          read <- all(elements.toVector)(one(property, _))
        yield property -> read
      }.map(_.toMap)
    case ujson.Arr(elements) if elements.isEmpty => Right(Map.empty)
    case _                                       => Left(Failure("", s"$name are not an object"))

  private def all[A, B](elements: Vector[A])(
      one: A => Either[Failure, B]
  ): Either[Failure, Vector[B]] =
    elements.foldLeft[Either[Failure, Vector[B]]](Right(Vector.empty)) { (done, element) =>
      for
        before <- done
        next <- one(element)
      yield before :+ next
    }

  private def statement(property: EntityId, json: ujson.Value): Either[Failure, Statement] =
    def failed(reason: String) = Failure(property.value, reason)
    for
      fields <- json.objOpt.toRight(failed("not an object"))
      mainsnak <- fields.get("mainsnak").toRight(failed("no mainsnak"))
      value <- snak(property, mainsnak)
      rank <- fields.get("rank").flatMap(_.strOpt).flatMap(rankOf).toRight(failed("no known rank"))
      qualifiers <- fields
        .get("qualifiers")
        .fold(Right(Map.empty))(byProperty(_, "qualifiers", snak))
        .left
        .map { case Failure(qualifier, reason) =>
          failed(if qualifier.isEmpty then reason else s"qualifier $qualifier: $reason")
        }
    yield Statement(property, value, rank, qualifiers)

  private def rankOf(name: String): Option[Rank] = name match
    case "preferred"  => Some(Rank.Preferred)
    case "normal"     => Some(Rank.Normal)
    case "deprecated" => Some(Rank.Deprecated)
    case _            => None

  private def snak(property: EntityId, json: ujson.Value): Either[Failure, StatementValue] =
    val value =
      for
        fields <- json.objOpt
        snaktype <- fields.get("snaktype").flatMap(_.strOpt)
        read <- snaktype match
          case "novalue"   => Some(StatementValue.NoValue)
          case "somevalue" => Some(StatementValue.SomeValue)
          case "value"     => fields.get("datavalue").flatMap(dataValue)
          case _           => None
      yield read
    value.toRight(Failure(property.value, "a snak that cannot be read"))

  private def dataValue(json: ujson.Value): Option[StatementValue] =
    for
      fields <- json.objOpt
      datatype <- fields.get("type").flatMap(_.strOpt)
      value <- fields.get("value")
      read <- datatype match
        case "wikibase-entityid" => entity(value)
        case "time"              => time(value)
        case "string"            => value.strOpt.map(StatementValue.Text(_))
        case other               => Some(StatementValue.Other(other))
    yield read

  private def entity(json: ujson.Value): Option[StatementValue] =
    json.objOpt
      .flatMap(_.get("id"))
      .flatMap(_.strOpt)
      .map(
        EntityId.parse(_).fold(StatementValue.Other("wikibase-entityid"))(StatementValue.Item(_))
      )

  private def time(json: ujson.Value): Option[StatementValue] =
    for
      fields <- json.objOpt
      written <- fields.get("time").flatMap(_.strOpt)
      precision <- fields.get("precision").flatMap(_.numOpt)
      calendar <- fields.get("calendarmodel").flatMap(_.strOpt)
    yield StatementValue.Time(written, precision.toInt, calendar)
