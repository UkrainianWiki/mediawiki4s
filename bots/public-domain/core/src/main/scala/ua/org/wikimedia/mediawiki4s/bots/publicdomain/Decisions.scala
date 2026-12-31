package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import ua.org.wikimedia.mediawiki4s.id.EntityId

/** What a person has decided about one candidate, with the link to where they found it. */
enum Decision:
  case Rehabilitated(item: EntityId, year: Int, source: String)
  case Died(item: EntityId, year: Int, source: String)
  case Include(item: EntityId, source: String)
  case Exclude(item: EntityId, why: String)
  case Remark(item: EntityId, text: String)

  /** The candidate the decision is about. */
  def about: EntityId = this match
    case Rehabilitated(item, _, _) => item
    case Died(item, _, _)          => item
    case Include(item, _)          => item
    case Exclude(item, _)          => item
    case Remark(item, _)           => item

/** What is wrong with a line of the decisions file; lines count from 1, the header's. */
final case class DecisionError(line: Int, message: String)

/** A decision with its line in the file. */
final case class DecisionLine(line: Int, decision: Decision)

/** The decisions file: a person's TSV in UTF-8 with the header `item kind value source`. Empty
  * lines and lines that start with `#` are skipped.
  */
object Decisions:

  private val Columns = Vector("item", "kind", "value", "source")
  private val Header = Columns.mkString("\t")
  private val Comment = "#"
  private val ByteOrderMark = "\uFEFF"
  private val Schemes = Vector("http://", "https://")
  private val MinYear = 1000
  private val MaxYear = 2100

  /** The decisions of `text` in its order, or every line that is wrong. */
  def read(text: String): Either[Vector[DecisionError], Vector[DecisionLine]] =
    val lines = text.stripPrefix(ByteOrderMark).linesIterator.toVector
    if !lines.headOption.map(_.trim).contains(Header) then
      Left(Vector(DecisionError(1, s"the first line must be the header $Header")))
    else
      val (errors, decisions) = lines.zipWithIndex
        .drop(1)
        .filterNot((line, _) => line.isBlank || line.startsWith(Comment))
        .map { (line, index) =>
          val number = index + 1
          decision(line).map(DecisionLine(number, _)).left.map(DecisionError(number, _))
        }
        .partitionMap(identity)
      if errors.isEmpty then Right(decisions) else Left(errors)

  /** An error for every line about an item that is not in `known`. An `Include` adds its item, so
    * it is never one.
    */
  def unknown(lines: Vector[DecisionLine], known: Set[EntityId]): Vector[DecisionError] =
    lines.flatMap { case DecisionLine(line, decision) =>
      val item = decision match
        case Decision.Include(_, _)             => None
        case Decision.Rehabilitated(item, _, _) => Some(item)
        case Decision.Died(item, _, _)          => Some(item)
        case Decision.Exclude(item, _)          => Some(item)
        case Decision.Remark(item, _)           => Some(item)
      item
        .filterNot(known.contains)
        .map(id => DecisionError(line, s"${id.value} is not a candidate"))
    }

  private def decision(line: String): Either[String, Decision] =
    val cells = line.split("\t", -1).toVector.map(_.trim)
    // An editor may strip the tabs of the empty cells at a line's end.
    cells.padTo(Columns.size, "") match
      case Vector(id, kind, value, source) =>
        EntityId
          .parse(id)
          .filterNot(_.isProperty)
          .toRight(s"'$id' is not an item id")
          .flatMap(decision(_, kind, value, source))
      case _ => Left(s"more than ${Columns.size} columns")

  private def decision(
      item: EntityId,
      kind: String,
      value: String,
      source: String
  ): Either[String, Decision] =
    def year = value.toIntOption
      .filter(year => year >= MinYear && year <= MaxYear)
      .toRight(s"'$value' is not a year")
    def link = Either.cond(
      Schemes.exists(source.startsWith),
      source,
      s"'$kind' needs a source that starts with ${Schemes.mkString(" or ")}"
    )
    def stated(what: String) = Either.cond(value.nonEmpty, value, s"'$kind' needs $what")

    kind match
      case "rehabilitated" =>
        for
          y <- year
          l <- link
        yield Decision.Rehabilitated(item, y, l)
      case "died" =>
        for
          y <- year
          l <- link
        yield Decision.Died(item, y, l)
      case "include" => link.map(Decision.Include(item, _))
      case "exclude" => stated("the reason as its value").map(Decision.Exclude(item, _))
      case "note"    => stated("the text as its value").map(Decision.Remark(item, _))
      case _         => Left(s"unknown kind '$kind'")
