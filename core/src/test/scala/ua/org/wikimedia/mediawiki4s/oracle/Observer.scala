package ua.org.wikimedia.mediawiki4s.oracle

import scala.annotation.tailrec

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Flag
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single

/** A request the server refused: the reader, the shape and the request, with the `ApiError` code.
  */
final case class Refusal(
    module: String,
    reader: Reader,
    shape: Shape,
    request: ApiRequest,
    code: String
)

/** What the observer saw of one module: the answers and the requests the server refused. */
final case class Observation(answers: Vector[Answer], refusals: Vector[Refusal])

/** One request the observer sends: its shape, the request and the prop values it sends. */
final case class Planned(shape: Shape, request: ApiRequest, props: Set[String])

/** Sends every request of a module as each reader and records the answers.
  *
  * @param readers
  *   the wiki of each reader; the readers are asked in the order of [[Reader]]
  * @param propValues
  *   the prop parameter's values of a module ([[OracleModules.propValues]])
  * @param examples
  *   MediaWiki's examples of a module, with their indices ([[Examples.of]])
  */
final class Observer(
    readers: Map[Reader, Wiki[Identity]],
    propValues: OracleModule => Vector[String],
    examples: OracleModule => Vector[(Int, Vector[(String, String)])]
):

  /** For every reader: each unit's request (Shape.Unit), the AllValues request, the prop parameter
    * with each value alone, the baseline and each example; continuation followed to the end and
    * merged ([[Answer.merge]]); an answer's `props` are the prop values its request sent. A request
    * the server refuses (an [[ApiError]]) becomes no answer and one [[Refusal]].
    *
    * The seeded rows are kept in one of two ways:
    *   - a request that sends every [[OracleModule.identityValues]] value (or a module without any)
    *     is kept by `seeded.keep(body, rows)`, each row by its own keys;
    *   - any other request (but a baseline) also goes out as its shadow ([[shadowOf]]); the rows of
    *     both answers under `rows` are paired by position, a row is kept when its shadow's row has
    *     a seeded state, and that state's name is written into it under [[Seeded.StateKey]]
    *     ([[labelled]]). When the two answers hold different counts of rows, nothing is kept and
    *     the request is a [[Refusal]] with the code [[Observer.Unaligned]]. The shadow's answer is
    *     not returned.
    *
    * An answer's body therefore may hold [[Seeded.StateKey]]: [[Observed]] ignores it, and a body
    * given to [[Probe]] (which strips its samples) or read as the server's goes through
    * [[Seeded.strip]] ([[Answer.serverBody]]).
    */
  def observe(module: OracleModule, seeded: Seeded): Observation =
    val outcomes = for
      reader <- Reader.values.toVector
      wiki <- readers.get(reader).toVector
      planned <- Observer.plan(module, seeded, reader, propValues(module), examples(module))
    yield ask(wiki, module, seeded, reader, planned)
    Observation(
      outcomes.collect { case Right(answer) => answer },
      outcomes.collect { case Left(refusal) => refusal }
    )

  private def ask(
      wiki: Wiki[Identity],
      module: OracleModule,
      seeded: Seeded,
      reader: Reader,
      planned: Planned
  ): Either[Refusal, Answer] =
    def refused(code: String): Either[Refusal, Answer] =
      Left(Refusal(module.path, reader, planned.shape, planned.request, code))
    try
      val merged = Answer.merge(Observer.fragments(wiki, planned.request))
      val kept = (module.rows, Observer.shadowOf(module, planned)) match
        case (Some(rows), Some(shadow)) =>
          Observer.labelled(merged, Answer.merge(Observer.fragments(wiki, shadow)), rows, seeded)
        case (Some(rows), None) => Some(seeded.keep(merged, rows))
        case (None, _)          => Some(merged)
      kept.fold(refused(Observer.Unaligned))(body =>
        Right(Answer(module.path, reader, planned.shape, planned.request, planned.props, body))
      )
    catch case error: ApiError => refused(error.code)

object Observer:

  /** The most answers one request's continuation may take; past it the observation fails. */
  val MaxSteps = 50

  /** The code of a [[Refusal]] whose request and shadow hold different counts of rows. */
  val Unaligned = "unaligned"

  /** The props of an answer of a module without a prop parameter (a fixed row): one value. */
  val FixedProps: Set[String] = Set("")

  private val ValueSeparator = '|'

  /** An observer of the 27 modules: their prop values and MediaWiki's examples. */
  def apply(readers: Map[Reader, Wiki[Identity]]): Observer =
    new Observer(readers, OracleModules.propValues, module => Examples.of(module.path))

  /** The requests of one reader, in order: the units, the AllValues request, each prop value alone
    * (on the AllValues request, so the binding's other parameters stay), the baseline and the
    * examples. A `restrictedValues` value is not asked alone by the anonymous reader (the server
    * refuses it outright, and the AllValues request leaves it out too); an `excludedValues` value
    * is asked alone, and the server's refusal becomes a line of the report.
    */
  def plan(
      module: OracleModule,
      seeded: Seeded,
      reader: Reader,
      values: Vector[String],
      examples: Vector[(Int, Vector[(String, String)])]
  ): Vector[Planned] =
    def planned(shape: Shape, request: ApiRequest): Planned =
      Planned(shape, request, propsOf(module, request))
    val units = module.units(seeded).map(unit => planned(Shape.Unit(unit.label), unit.request))
    val all = module.allValues(seeded, reader)
    val alone = for
      request <- all.toVector
      wire <- module.propParameter.toVector
      value <- values.filterNot(restricted(module, reader))
    yield planned(Shape.PropValue(value), request.param(wire, Multi(Seq(value))))
    val baseline = module.baseline(seeded).map(Planned(Shape.Baseline, _, Set.empty))
    val documented = examples.flatMap((index, example) =>
      Examples.request(module, seeded, example).map(planned(Shape.Example(index), _))
    )
    units ++ all.map(planned(Shape.AllValues, _)) ++ alone ++ baseline ++ documented

  /** Whether the server refuses the value to the reader outright. */
  private def restricted(module: OracleModule, reader: Reader)(value: String): Boolean =
    reader == Reader.Anonymous && module.restrictedValues(value)

  /** The prop values the request sends: the prop parameter's value split on `|`, none when it is
    * absent or empty; [[FixedProps]] for a module without a prop parameter.
    */
  def propsOf(module: OracleModule, request: ApiRequest): Set[String] =
    module.propParameter.fold(FixedProps)(sentValues(request, _).toSet)

  /** The values of the parameter `wire` in the request, in order; none when it is absent. */
  private def sentValues(request: ApiRequest, wire: String): Vector[String] =
    request.params.collectFirst { case (`wire`, value) => sent(value) }.getOrElse(Vector.empty)

  private def sent(value: ParamValue): Vector[String] = value match
    case Multi(values) => values.toVector.filter(_.nonEmpty)
    case Single(text)  => text.split(ValueSeparator).toVector.filter(_.nonEmpty)
    case Flag          => Vector.empty

  /** The shadow of a planned request: the same request with the module's identity values its prop
    * parameter lacks added after the values it sends. None for a request that sends them all, for a
    * module without rows or a prop parameter, and for a baseline, which asks no module.
    */
  def shadowOf(module: OracleModule, planned: Planned): Option[ApiRequest] =
    val missing = module.identityValues.filterNot(planned.props).toVector.sorted
    for
      wire <- module.propParameter
      _ <- module.rows
      if missing.nonEmpty && planned.shape != Shape.Baseline
    yield planned.request.param(wire, Multi(sentValues(planned.request, wire) ++ missing))

  /** The body with each row under `rows` paired with the shadow's row at the same position: kept,
    * with the shadow row's seeded state under [[Seeded.StateKey]], when that state is defined, else
    * dropped; an element that is not an object is kept. None when the two hold different counts of
    * rows.
    */
  def labelled(
      body: ujson.Value,
      shadow: ujson.Value,
      rows: KeyPath,
      seeded: Seeded
  ): Option[ujson.Value] =
    val elements = rowElements(rows)
    val states = KeyPath.at(shadow, elements).map {
      case row: ujson.Obj => seeded.stateOf(row)
      case _              => None
    }
    Option.when(states.size == KeyPath.at(body, elements).size)(
      relabel(ujson.copy(body), elements.segments, states.iterator)
    )

  private def rowElements(rows: KeyPath): KeyPath =
    if rows.segments.lastOption.contains(KeyPath.Elements) then rows else rows.elements

  /** Walks `segments` as [[KeyPath.at]] does, taking one state per row in the same order. */
  private def relabel(
      value: ujson.Value,
      segments: Vector[String],
      states: Iterator[Option[StateId]]
  ): ujson.Value =
    (value, segments) match
      case (ujson.Arr(items), Vector(KeyPath.Elements)) =>
        ujson.Arr.from(items.flatMap { item =>
          val state = states.next()
          item match
            case ujson.Obj(fields) =>
              state.map(found =>
                ujson.Obj.from(fields.toSeq :+ (Seeded.StateKey -> ujson.Str(found.name)))
              )
            case other => Some(other)
        })
      case (ujson.Arr(items), KeyPath.Elements +: rest) =>
        ujson.Arr.from(items.map(relabel(_, rest, states)))
      case (ujson.Obj(fields), key +: rest) if key != KeyPath.Elements && fields.contains(key) =>
        ujson.Obj.from(
          fields.map((name, child) =>
            name -> (if name == key then relabel(child, rest, states) else child)
          )
        )
      case _ => value

  /** Every answer body of the request, its continuation followed to the end; an [[ApiError]] of any
    * step is thrown, and an `IllegalStateException` when the continuation does not advance or takes
    * more than [[MaxSteps]] answers.
    */
  def fragments(wiki: Wiki[Identity], request: ApiRequest): Vector[ujson.Value] =
    @tailrec
    def follow(
        position: Option[Continuation],
        bodies: Vector[ujson.Value]
    ): Vector[ujson.Value] =
      if bodies.size >= MaxSteps then
        throw IllegalStateException(
          s"the continuation of ${request.action} took more than $MaxSteps answers: $request"
        )
      val response = wiki.request(position.fold(request)(request.continued))
      val next = response.next.fold(error => throw error, identity)
      val collected = bodies :+ response.body
      next match
        case None                                                  => collected
        case Some(continuation) if position.contains(continuation) =>
          throw IllegalStateException(
            s"the continuation of ${request.action} does not advance: ${continuation.params}"
          )
        case Some(continuation) => follow(Some(continuation), collected)
    follow(None, Vector.empty)
