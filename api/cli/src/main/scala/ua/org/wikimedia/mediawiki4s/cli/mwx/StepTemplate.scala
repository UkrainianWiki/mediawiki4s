package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.file.Files

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.apidocs.{Layout, ParamKind}
import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** A row that feeds a step: a line of stdin, or a JSON object (of stdin or of the step before),
  * with its number in the step's input, counted from 1.
  */
private[mediawiki4s] enum Row:
  case Line(text: String, number: Int)
  case Json(value: ujson.Value, number: Int)

  def number: Int

/** How a hole takes its value from a row. */
private[mediawiki4s] enum Fill:

  /** As the value is written, its placeholders filled. */
  case Written(template: Template)

/** A placeholder of a step: the parameter it is in, whether the parameter takes several values, how
  * it is filled, and, in a parameter of several values, the place of its value among them.
  */
private[mediawiki4s] final case class Hole(param: String, multi: Boolean, fill: Fill, element: Int)

/** One row's value for each hole of a step, in the order of the holes. */
private[mediawiki4s] final case class Filled(values: Vector[String])

/** Why a row gives no value. */
private[mediawiki4s] enum RowProblem:

  /** The row lacks a field a hole takes. */
  case NoField(number: Int, path: FieldPath)

  /** A field a hole takes is an object or an array. */
  case NotAValue(number: Int, path: FieldPath)

  /** A line of stdin is not a JSON object, and a hole takes a field. */
  case NotJson(number: Int)

  /** More than one field of the row gives several values. */
  case ManyArrays(number: Int, paths: Vector[FieldPath])

  /** A condition of a link leaves the row out. */
  case LeftOut

/** A step of a chain: its action and words read once into a request whose parameters may hold
  * placeholders ([[Template]]), filled for each batch of rows.
  */
private[mediawiki4s] final case class StepTemplate(
    action: String,
    built: Built,
    holes: Vector[Hole],
    facts: Facts
):

  /** One request per row: a hole is in a parameter of one value. */
  def perRow: Boolean = holes.exists(!_.multi)

  /** The step takes stdin's lines as they are (`{}`). */
  def wholeLines: Boolean = templates.exists(_.whole)

  private def templates: Vector[Template] = holes.map { hole =>
    hole.fill match
      case Fill.Written(template) => template
  }

  /** The values of `row` for the holes: one [[Filled]] for each value of the one field that gives
    * several (an array path), the other fields' values repeated beside each; none when that field
    * gives none.
    */
  def fill(row: Row): Either[RowProblem, Vector[Filled]] = row match
    case Row.Line(text, number) =>
      if templates.exists(_.fields.nonEmpty) then Left(RowProblem.NotJson(number))
      else Right(Vector(Filled(templates.map(_.render(Map.empty, text)))))
    case Row.Json(value, number) =>
      val paths = templates.flatMap(_.fields).distinct
      val read = paths.map(path => path -> FieldPath.read(path, value))
      read
        .collectFirst {
          case (path, FieldValue.Missing)   => RowProblem.NoField(number, path)
          case (path, FieldValue.NotAValue) => RowProblem.NotAValue(number, path)
        }
        .toLeft {
          read.collect { case (path, FieldValue.Values(values)) => path -> values }.toMap
        }
        .flatMap(values => units(values, paths, number))

  private def units(
      values: Map[FieldPath, Vector[String]],
      paths: Vector[FieldPath],
      number: Int
  ): Either[RowProblem, Vector[Filled]] =
    val many = paths.filter(path => values.get(path).forall(_.size != 1))
    def filled(chosen: Map[FieldPath, String]) = Filled(templates.map(_.render(chosen, "")))
    val single = values.collect { case (path, Vector(one)) => path -> one }
    if values.exists((_, found) => found.isEmpty) then Right(Vector.empty)
    else
      many match
        case Vector()     => Right(Vector(filled(single)))
        case Vector(path) => Right(values(path).map(value => filled(single + (path -> value))))
        case several      => Left(RowProblem.ManyArrays(number, several))

  /** The request of `units`: a hole of a parameter of several values takes every unit's value, each
    * once, in order, beside the parameter's other values; a hole of one value takes the first
    * unit's.
    */
  def request(units: Vector[Filled]): ApiRequest =
    val params = built.params.map { (name, value) =>
      val inside = holes.zipWithIndex.collect {
        case (hole, index) if hole.param == name => hole -> index
      }
      value match
        case ParamValue.Multi(elements) if inside.nonEmpty =>
          val at = inside.map((hole, index) => hole.element -> index).toMap
          val expanded = elements.toVector.zipWithIndex.flatMap { (element, place) =>
            at.get(place).fold(Vector(element))(index => units.map(_.values(index)))
          }
          name -> ParamValue.Multi(expanded.distinct)
        case ParamValue.Single(_) if inside.nonEmpty =>
          val index = inside.map((_, index) => index).head
          name -> ParamValue.Single(units.headOption.fold("")(_.values(index)))
        case other => name -> other
    }
    Requests.build(action, built.copy(params = params), facts)

private[mediawiki4s] object StepTemplate:

  /** Paraminfo's types of free text, whose braces are always sent as written. */
  private val FreeText = Set("text", "raw", "password")

  /** The step of `action` and its words, read as a single read's are ([[ParamReader.read]]), with a
    * hole for each value that holds a placeholder, but in a parameter of free text and in a secret.
    * A step that takes both the whole line (`{}`) and a field is refused.
    */
  def of(
      action: String,
      words: Vector[Word],
      facts: Facts,
      env: Map[String, String],
      unknown: Boolean
  ): Either[UsageError, StepTemplate] =
    for
      built <- ParamReader.read(action, words, facts, env, Files.readAllBytes, unknown)
      layout <- ParamReader.layout(action, words, facts, unknown)
      holes = holesOf(built, layout)
      step = StepTemplate(action, built, holes, facts)
      _ <- Either.cond(
        !(step.wholeLines && step.templates.exists(_.fields.nonEmpty)),
        (),
        UsageError("{} takes stdin's lines as they are, {field} a field of JSON lines: use one")
      )
    yield step

  private def holesOf(built: Built, layout: Layout): Vector[Hole] =
    built.params
      .filterNot((name, _) => built.secrets(name) || freeText(name, layout))
      .flatMap { (name, value) =>
        value match
          case ParamValue.Single(text) =>
            val template = Template.parse(text)
            Vector(Hole(name, multi = false, Fill.Written(template), 0))
              .filterNot(_ => template.plain)
          case ParamValue.Multi(elements) =>
            elements.toVector.zipWithIndex.collect {
              case (element, place) if !Template.parse(element).plain =>
                Hole(name, multi = true, Fill.Written(Template.parse(element)), place)
            }
          case ParamValue.Flag => Vector.empty
      }

  private def freeText(name: String, layout: Layout): Boolean =
    layout
      .lookup(name)
      .exists(found =>
        found.doc.kind match
          case ParamKind.Text(typeName) => FreeText(typeName)
          case _                        => false
      )
