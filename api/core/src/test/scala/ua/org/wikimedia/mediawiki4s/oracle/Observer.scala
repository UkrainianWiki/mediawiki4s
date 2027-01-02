package ua.org.wikimedia.mediawiki4s.oracle

import scala.annotation.tailrec
import scala.util.control.NonFatal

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
  * @param newerValues
  *   the prop values a scanned version lists and 1.47 lacks, asked alone ([[Shape.NewerPropValue]])
  * @param examples
  *   MediaWiki's examples of a module, with their indices ([[Examples.of]])
  */
final class Observer(
    readers: Map[Reader, Wiki[Identity]],
    propValues: OracleModule => Vector[String],
    newerValues: OracleModule => Vector[String],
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
    *   - any other request (but a baseline) also goes out as its shadow ([[shadowOf]], which
    *     explains a request without the prop parameter); the rows of both answers under `rows` are
    *     paired by position, a row is kept when its shadow's row has a seeded state, and that
    *     state's name is written into it under [[Seeded.StateKey]] ([[labelled]]). When the rows do
    *     not pair (another count, or a key of a row that its shadow's row lacks or holds with
    *     another value), the pair is asked once more; when it still does not pair, nothing is kept
    *     and the request is a [[Refusal]] with the code [[Observer.Unaligned]], which no entry of
    *     [[OracleRefusals]] may expect. The shadow's answer is not returned; its refusal is the
    *     request's, its code after [[Observer.ShadowPrefix]].
    *
    * A failed assertion or an internal error of the server ([[Observer.fatal]]) is thrown: it fails
    * the observation and is never a refusal. A newer prop value's request is the exception: only
    * its failed assertion is thrown, and any other failure is its refusal ([[Observer.tolerant]]).
    *
    * An answer's body therefore may hold [[Seeded.StateKey]]: [[Observed]] ignores it, and a body
    * given to [[Probe]] (which strips its samples) or read as the server's goes through
    * [[Seeded.strip]] ([[Answer.serverBody]]).
    */
  def observe(module: OracleModule, seeded: Seeded): Observation =
    val outcomes = for
      reader <- Reader.values.toVector
      wiki <- readers.get(reader).toVector
      planned <- Observer.plan(
        module,
        seeded,
        reader,
        propValues(module),
        newerValues(module),
        examples(module)
      )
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
    def answered(request: ApiRequest, prefix: String): Either[String, ujson.Value] =
      try Right(Answer.merge(Observer.fragments(wiki, request, Observer.followed(planned.shape))))
      catch case error: ApiError if !Observer.fatal(error) => Left(prefix + error.code)
    def pair(rows: KeyPath, shadow: ApiRequest): Either[String, Option[ujson.Value]] =
      for
        merged <- answered(planned.request, "")
        shadowed <- answered(shadow, Observer.ShadowPrefix)
      yield Observer.labelled(merged, shadowed, rows, seeded)
    // Another spec's write between a request and its shadow unaligns them: the pair is asked once
    // more before it is given up as unaligned.
    def again(rows: KeyPath, shadow: ApiRequest): Either[String, ujson.Value] =
      for
        second <- pair(rows, shadow)
        body <- second.toRight(Observer.Unaligned)
      yield body
    def aligned(rows: KeyPath, shadow: ApiRequest): Either[String, ujson.Value] =
      for
        first <- pair(rows, shadow)
        body <- first.fold(again(rows, shadow))(Right(_))
      yield body
    def body: Either[String, ujson.Value] =
      (module.rows, Observer.shadowOf(module, planned)) match
        case (Some(rows), Some(shadow)) => aligned(rows, shadow)
        case (Some(rows), None)         => answered(planned.request, "").map(seeded.keep(_, rows))
        case (None, _)                  => answered(planned.request, "")
    val outcome = for kept <- planned.shape match
        case Shape.NewerPropValue(_) => Observer.tolerant(body)
        case _                       => body
    yield Answer(module.path, reader, planned.shape, planned.request, planned.props, kept)
    outcome.left.map(Refusal(module.path, reader, planned.shape, planned.request, _))

object Observer:

  /** The most answers one request's continuation may take; past it the observation fails. */
  val MaxSteps = 50

  /** Whether a shape's request is followed to the end of its continuation: every shape but an
    * example, whose first answer shows its shape. An example names no limit and no time bound (the
    * oracle's own requests of `logevents`, `recentchanges` and `allrevisions` go back to the
    * seeding's start only, `Seeded.since`), so on a container seeded many times the server's
    * default limit would take more than [[MaxSteps]] answers.
    */
  def followed(shape: Shape): Boolean = shape match
    case Shape.Example(_) => false
    case _                => true

  /** The code of a [[Refusal]] whose shadow's rows do not pair with its own ([[labelled]]). */
  val Unaligned = "unaligned"

  /** What precedes the code of a [[Refusal]] of a shadow request (`shadow:permissiondenied`). */
  val ShadowPrefix = "shadow:"

  /** The prefix of a failed assertion's code, which fails the observation in every request. */
  private val AssertPrefix = "assert"

  /** The prefixes of the codes that fail the observation rather than refuse one request: a failed
    * assertion (`assertuserfailed`, `assertnameduserfailed`: the reader's session is lost, and
    * every later request would be refused, its goals passing on nothing) and an internal error of
    * the server.
    */
  val FatalPrefixes: Vector[String] = Vector(AssertPrefix, "internal_api_error")

  /** Whether the error fails the observation ([[FatalPrefixes]]). */
  def fatal(error: ApiError): Boolean = FatalPrefixes.exists(error.code.startsWith)

  /** A newer prop value's outcome, which never fails the observation but by a failed assertion (the
    * reader's session is lost): any other [[ApiError]] is a refusal with its code, an internal
    * error's too, and any other non-fatal throw (an unreadable answer, a continuation past
    * [[MaxSteps]]) a refusal with the exception class's simple name.
    */
  def tolerant(outcome: => Either[String, ujson.Value]): Either[String, ujson.Value] =
    try outcome
    catch
      case error: ApiError if !error.code.startsWith(AssertPrefix) => Left(error.code)
      case error: ApiError                                         => throw error
      case NonFatal(error) => Left(error.getClass.getSimpleName)

  /** The props of an answer of a module without a prop parameter (a fixed row): one value. */
  val FixedProps: Set[String] = Set("")

  private val ValueSeparator = '|'

  /** An observer of the 27 modules: their prop values and MediaWiki's examples. */
  def apply(readers: Map[Reader, Wiki[Identity]]): Observer =
    new Observer(
      readers,
      OracleModules.propValues,
      _ => Vector.empty,
      module => Examples.of(module.path)
    )

  /** An observer of the modules without a binding ([[RecordedModules]]). */
  def recording(readers: Map[Reader, Wiki[Identity]]): Observer =
    new Observer(
      readers,
      RecordedModules.propValues,
      _ => Vector.empty,
      module => Examples.of(module.path)
    )

  /** An observer that also asks each of `newerValues` alone ([[Shape.NewerPropValue]]). */
  def forScan(
      readers: Map[Reader, Wiki[Identity]],
      newerValues: OracleModule => Vector[String]
  ): Observer =
    new Observer(
      readers,
      OracleModules.propValues,
      newerValues,
      module => Examples.of(module.path)
    )

  /** The requests of one reader, in order: the units, the AllValues request, each prop value alone
    * (on the AllValues request, so the binding's other parameters stay), the newer values alone
    * (after them; a fixed row's on its unit's request, its prop parameter as its 1.47 snapshot
    * names it, [[OracleModules.snapshotPropParameter]], set to the value, which is the answer's one
    * prop value), the baseline and the examples. A `restrictedValues` value is not asked alone by
    * the anonymous reader (the server refuses it outright, and the AllValues request leaves it out
    * too); an `excludedValues` value is asked alone, and the server's refusal becomes a line of the
    * report.
    */
  def plan(
      module: OracleModule,
      seeded: Seeded,
      reader: Reader,
      values: Vector[String],
      newer: Vector[String],
      examples: Vector[(Int, Vector[(String, String)])]
  ): Vector[Planned] =
    def planned(shape: Shape, request: ApiRequest): Planned =
      Planned(shape, request, propsOf(module, request))
    val claimUnits = module.units(seeded)
    val units = claimUnits.map(unit => planned(Shape.Unit(unit.label, unit.form), unit.request))
    val all = module.allValues(seeded, reader)
    val alone = for
      request <- all.toVector
      wire <- module.propParameter.toVector
      value <- values.filterNot(restricted(module, reader))
    yield planned(Shape.PropValue(value), request.param(wire, Multi(Seq(value))))
    val newerAlone = module.propParameter match
      case Some(wire) =>
        for
          request <- all.toVector
          value <- newer.filterNot(restricted(module, reader))
        yield planned(Shape.NewerPropValue(value), request.param(wire, Multi(Seq(value))))
      case None =>
        for
          unit <- claimUnits.find(rowUnit).toVector
          wire <- OracleModules.snapshotPropParameter(module.path).toVector
          value <- newer.filterNot(restricted(module, reader))
        yield Planned(
          Shape.NewerPropValue(value),
          unit.request.param(wire, Multi(Seq(value))),
          Set(value)
        )
    val baseline = module.baseline(seeded).map(Planned(Shape.Baseline, _, Set.empty))
    val documented = examples.flatMap((index, example) =>
      Examples.request(module, seeded, example).map(planned(Shape.Example(index), _))
    )
    units ++ all.map(planned(Shape.AllValues, _)) ++ alone ++ newerAlone ++ baseline ++ documented

  /** Whether the unit is a fixed row's own, of its main form. */
  private def rowUnit(unit: ClaimUnit): Boolean =
    unit.label == Claims.Row && unit.form == Shape.MainForm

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
    sentParameter(request, wire).fold(Vector.empty[String])(sent)

  private def sentParameter(request: ApiRequest, wire: String): Option[ParamValue] =
    request.params.collectFirst { case (`wire`, value) => value }

  private def sent(value: ParamValue): Vector[String] = value match
    case Multi(values) => values.toVector.filter(_.nonEmpty)
    case Single(text)  => text.split(ValueSeparator).toVector.filter(_.nonEmpty)
    case Flag          => Vector.empty

  /** The shadow of a planned request: the same request with the prop parameter set to the values it
    * sends, then the module's identity values it lacks. A request without the prop parameter (an
    * example's) gets from the server the parameter's defaults ([[OracleModule.propDefaults]]), so
    * those stand for what it sends: its shadow sends them with the identity values, which brings
    * the same rows with the same keys and the identity's besides; when the defaults hold every
    * identity value it gets none. None also for a request that sends them all, for a module without
    * rows or a prop parameter, and for a baseline, which asks no module.
    */
  def shadowOf(module: OracleModule, planned: Planned): Option[ApiRequest] =
    for
      wire <- module.propParameter
      _ <- module.rows
      sends = sentParameter(planned.request, wire).fold(module.propDefaults)(sent)
      missing = module.identityValues.filterNot(sends.contains).toVector.sorted
      if missing.nonEmpty && planned.shape != Shape.Baseline
    yield planned.request.param(wire, Multi(sends ++ missing))

  /** The body with each row under `rows` paired with the shadow's row at the same position: kept,
    * with the shadow row's seeded state under [[Seeded.StateKey]], when that state is defined, else
    * dropped; an element that is not an object is kept. An empty array is PHP's empty row (an
    * object without keys, which `prop=redirects` with `rdprop=fragment` alone writes for a redirect
    * to the whole page): it pairs with any object and is kept as an object of the state alone. None
    * (unaligned) when the two hold different counts of rows, or when a pair differs: the shadow's
    * row must hold every key of the body's row with the same value (a superset), and an element
    * that is not an object must equal its shadow's. A container above the rows whose rows were all
    * dropped is dropped too ([[Seeded.pruneEmptied]]).
    */
  def labelled(
      body: ujson.Value,
      shadow: ujson.Value,
      rows: KeyPath,
      seeded: Seeded
  ): Option[ujson.Value] =
    val elements = rowElements(rows)
    val own = KeyPath.at(body, elements)
    val shadows = KeyPath.at(shadow, elements)
    val aligned = own.size == shadows.size && own.zip(shadows).forall(pairs)
    val states = shadows.map {
      case row: ujson.Obj => seeded.stateOf(row)
      case _              => None
    }
    Option.when(aligned)(
      Seeded.pruneEmptied(body, relabel(ujson.copy(body), elements.segments, states.iterator), rows)
    )

  /** Whether the shadow's row holds every key of the row with the same value. */
  private def pairs(row: ujson.Value, shadow: ujson.Value): Boolean = (row, shadow) match
    case (ujson.Obj(fields), ujson.Obj(shadowFields)) =>
      fields.forall((key, value) => shadowFields.get(key).contains(value))
    case (ujson.Arr(items), ujson.Obj(_)) => items.isEmpty
    case _                                => row == shadow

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
            case ujson.Arr(empty) if empty.isEmpty =>
              state.map(found => ujson.Obj(Seeded.StateKey -> ujson.Str(found.name)))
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

  /** Every answer body of the request, its continuation followed to the end (`whole`), or its first
    * answer alone; an [[ApiError]] of any step is thrown, and an `IllegalStateException` when the
    * continuation does not advance or takes more than [[MaxSteps]] answers.
    */
  def fragments(
      wiki: Wiki[Identity],
      request: ApiRequest,
      whole: Boolean
  ): Vector[ujson.Value] =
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
        case _ if !whole                                           => collected
        case None                                                  => collected
        case Some(continuation) if position.contains(continuation) =>
          throw IllegalStateException(
            s"the continuation of ${request.action} does not advance: ${continuation.params}"
          )
        case Some(continuation) => follow(Some(continuation), collected)
    follow(None, Vector.empty)
