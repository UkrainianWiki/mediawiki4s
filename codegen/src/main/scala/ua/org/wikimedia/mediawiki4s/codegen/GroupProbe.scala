package ua.org.wikimedia.mediawiki4s.codegen

import scala.annotation.tailrec
import scala.collection.immutable.Queue

/** What the probe sees of one answer: the error's code and key, and the names in its message's
  * parameters by position (a `<var>name</var>`, a plain name or a list of them; none for a number).
  */
final case class ProbeError(code: String, key: String, params: Vector[Vector[String]])

/** The wiki as the probe asks it: `params` are a module's own parameters, prefixed; the wiki adds
  * the action, the module's name and its token, and answers with its first error or none.
  */
trait ProbeWiki:
  def send(module: SnapshotModule, params: Map[String, String]): Option[ProbeError]

/** Finds which parameters of a module exclude each other by asking a wiki, as the trial of
  * `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-31-exclusive-params/` did.
  *
  * First the required parameters are sent, adding one that an error names as missing until the wiki
  * accepts them; an error that a parameter of a group is missing records the group as `only` or
  * `least`. Then every parameter with a sample value is sent, and each clash is explored with each
  * of its members kept in turn, until no new set of dropped parameters is left. Two parameters that
  * clashed may not both be sent: the largest sets of which every two clashed are the `max` groups
  * (parse's three overlapping checks are found as pairs), but for one that is an `only` group. A
  * conflict with a trigger is a `conflict` group of everything that conflicted with that trigger.
  */
object GroupProbe:

  /** The most requests of one module's second step: a guard against an exploration that runs away,
    * not a bound of the recording. Reaching it fails the probe; nothing is recorded in part.
    */
  val Guard: Int = 10000

  private val RequiredRounds = 10
  private val LargeInteger = 999999L

  /** Never sent: the token and the continuation, which the session and no group own, and
    * `exportnowrap`, which makes `query`'s answer the export's XML.
    */
  private val Never = Set("token", "continue", "exportnowrap")
  private val Template = "\\{[a-z]+\\}".r
  private val Slot = "main"
  private val ClashKey = "apierror-invalidparammix"
  private val ConflictKey = "apierror-invalidparammix-cannotusewith"
  private val OneOfKey = "apierror-missingparam-one-of"
  private val AtLeastOneKey = "apierror-missingparam-at-least-one-of"
  private val MissingKeys = Set("apierror-missingparam", "paramvalidator-missingparam")
  private val Generator = "generator"
  private val Required = "required"
  private val Optional = "optional"

  private val ByType = Map(
    "string" -> "Example",
    "text" -> "x",
    "title" -> "Main Page",
    "limit" -> "1",
    "boolean" -> "1",
    "timestamp" -> "2026-01-01T00:00:00Z",
    "user" -> "ExampleUser",
    "namespace" -> "0",
    "expiry" -> "1 day",
    "raw" -> "x"
  )
  private val NoSample = Set("upload", "password")
  private val Enumeration = "enum"

  /** A value `param` accepts that changes nothing the probe looks at, or none for a file, a
    * password and an enumeration recorded without its values (the wiki's own tags: any other value
    * fails as `badtags` and hides the checks after it).
    */
  def sample(param: SnapshotParam): Option[String] =
    val name = param.name
    if name.endsWith("contentmodel") then Some("wikitext")
    else if name.endsWith("contentformat") then Some("text/x-wiki")
    else if name.endsWith("expiry") then Some("infinite")
    else if NoSample(param.typeName) then None
    else if param.typeName == Enumeration || param.values.nonEmpty then param.values.headOption
    else if param.typeName == "integer" then
      val high = param.max.fold(LargeInteger)(math.min(_, LargeInteger))
      Some(param.min.fold(high)(math.max(_, high)).toString)
    else Some(ByType.getOrElse(param.typeName, "x"))

  private final case class Found(
      only: Vector[Set[String]] = Vector.empty,
      least: Vector[Set[String]] = Vector.empty,
      clashes: Vector[Set[String]] = Vector.empty,
      conflicts: Vector[Conflict] = Vector.empty,
      unreached: Vector[Unreached] = Vector.empty
  )

  private final case class Conflict(trigger: String, members: Set[String])

  def probe(module: SnapshotModule, wiki: ProbeWiki): ModuleGroups =
    val every = (module.parameters ++ module.templated)
      .map(p => p.copy(name = Template.replaceAllIn(p.name, Slot)))
    val params = every.filterNot(p => Never(p.name))
    val byName = params.map(p => p.name -> p).toMap
    // an error's names are read against every parameter: one never sent is still a member
    val known = every.map(_.name).toSet
    def sampled(name: String): Option[String] = byName.get(name).flatMap(sample)
    def send(values: Map[String, String]): Option[ProbeError] =
      wiki.send(module, values.map((name, value) => (module.prefix + name) -> value))
    def resolve(name: String): Option[String] =
      Option
        .when(name.startsWith(module.prefix))(name.stripPrefix(module.prefix))
        .filter(known)
        .orElse(Option.when(known(name))(name))
    def at(error: ProbeError, index: Int): Vector[String] =
      error.params.lift(index).toVector.flatten.flatMap(resolve).distinct
    def all(error: ProbeError): Vector[String] = error.params.flatten.flatMap(resolve).distinct

    @tailrec def required(
        values: Map[String, String],
        round: Int,
        found: Found
    ): (Map[String, String], Found) =
      if round == RequiredRounds then (values, found)
      else
        send(values) match
          case None        => (values, found)
          case Some(error) =>
            val named = if MissingKeys(error.key) then all(error) else at(error, 0)
            val recorded = error.key match
              case OneOfKey                => Some(found.copy(only = found.only :+ named.toSet))
              case AtLeastOneKey           => Some(found.copy(least = found.least :+ named.toSet))
              case key if MissingKeys(key) => Some(found)
              case _                       => None
            val next = for
              f <- recorded
              name <- named.find(n => !values.contains(n) && sampled(n).isDefined)
              value <- sampled(name)
            yield (values + (name -> value), f)
            next match
              case Some((more, f)) => required(more, round + 1, f)
              case None            =>
                val f = recorded.getOrElse(found)
                (
                  values,
                  f.copy(unreached = f.unreached :+ Unreached(Required, error.code, error.key))
                )

    val (base, first) = required(
      params.filter(_.required).flatMap(p => sample(p).map(p.name -> _)).toMap,
      0,
      Found()
    )
    val full =
      base ++ params.filterNot(p => base.contains(p.name)).flatMap(p => sample(p).map(p.name -> _))

    @tailrec def explore(
        queue: Queue[Set[String]],
        seen: Set[Set[String]],
        spent: Int,
        found: Found
    ): Found =
      queue.dequeueOption match
        case None                                   => found
        case Some((dropped, rest)) if seen(dropped) => explore(rest, seen, spent, found)
        case Some(_) if spent == Guard              =>
          throw CrawlError(
            s"${module.path}: the probe spent $Guard requests and was not done; nothing recorded"
          )
        case Some((dropped, rest)) =>
          val sent = full -- dropped
          val now = seen + dropped
          send(sent) match
            case None        => explore(rest, now, spent + 1, found)
            case Some(error) =>
              val named = all(error).filter(sent.contains)
              val conflicts = at(error, 0).filter(sent.contains)
              val trigger = at(error, 1).filter(sent.contains)
              if error.key == ClashKey && named.size > 1 then
                val keeps = named.map(keep => dropped ++ named.filterNot(_ == keep))
                explore(
                  rest ++ keeps,
                  now,
                  spent + 1,
                  found.copy(clashes = found.clashes :+ named.toSet)
                )
              else if error.key == ConflictKey && conflicts.nonEmpty && trigger.size == 1 then
                val conflict = Conflict(trigger.head, conflicts.toSet)
                explore(
                  rest :+ (dropped ++ conflicts) :+ (dropped ++ trigger),
                  now,
                  spent + 1,
                  found.copy(conflicts = found.conflicts :+ conflict)
                )
              else if named.nonEmpty then explore(rest :+ (dropped ++ named), now, spent + 1, found)
              else
                val lost = Unreached(Optional, error.code, error.key)
                explore(rest, now, spent + 1, found.copy(unreached = found.unreached :+ lost))

    // with a generator the page set takes its other parameters as the generator's input and skips
    // its own checks (ApiPageSet::executeInternal), so the set without it is explored too
    val withoutGenerator = Option.when(full.contains(Generator))(Set(Generator))
    val found = explore(Queue(Set.empty[String]) ++ withoutGenerator, Set.empty, 0, first)
    val only = found.only.distinct
    val max = cliques(found.clashes).filterNot(c => only.exists(c.subsetOf))
    val conflicts = found.conflicts.groupMapReduce(_.trigger)(_.members)(_ ++ _)
    Groups
      .sorted(
        GroupsFile(
          "",
          Vector(
            ModuleGroups(
              module.path,
              only.map(g => RecordedGroup(GroupCheck.Only, g.toVector, None)) ++
                max.map(g => RecordedGroup(GroupCheck.Max, g.toVector, None)) ++
                found.least.map(g => RecordedGroup(GroupCheck.Least, g.toVector, None)) ++
                conflicts.toVector.map((t, g) =>
                  RecordedGroup(GroupCheck.Conflict, g.toVector, Some(t))
                ),
              found.unreached
            )
          )
        )
      )
      .modules
      .head

  private final case class Grown(
      candidates: Set[String],
      excluded: Set[String],
      found: Vector[Set[String]]
  )

  /** The largest sets of which every two members were in one clash (Bron and Kerbosch, with a
    * pivot).
    */
  private def cliques(clashes: Vector[Set[String]]): Vector[Set[String]] =
    val pairs = for
      clash <- clashes
      a <- clash.toVector
      b <- clash.toVector
      if a != b
    yield (a, b)
    val neighbours: Map[String, Set[String]] =
      pairs.groupMapReduce((a, _) => a)((_, b) => Set(b))(_ ++ _)
    def around(name: String): Set[String] = neighbours.getOrElse(name, Set.empty)
    def grow(
        clique: Set[String],
        candidates: Set[String],
        excluded: Set[String]
    ): Vector[Set[String]] =
      if candidates.isEmpty && excluded.isEmpty then Vector(clique)
      else
        val pivot =
          (candidates ++ excluded).toVector.sorted.maxBy(n => (around(n) & candidates).size)
        (candidates -- around(pivot)).toVector.sorted
          .foldLeft(Grown(candidates, excluded, Vector.empty)) { (state, name) =>
            Grown(
              state.candidates - name,
              state.excluded + name,
              state.found ++ grow(
                clique + name,
                state.candidates & around(name),
                state.excluded & around(name)
              )
            )
          }
          .found
    grow(Set.empty, neighbours.keySet, Set.empty).filter(_.size > 1)
