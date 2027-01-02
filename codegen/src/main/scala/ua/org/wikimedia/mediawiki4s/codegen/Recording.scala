package ua.org.wikimedia.mediawiki4s.codegen

import scala.util.control.NonFatal

/** What the response oracle saw of one key (`KeyFacts` in core's tests): JSON types, prop values,
  * states and kinds, never a value.
  *
  * @param path
  *   its path under the rows; an array's elements end in `[]`, the values of an object keyed by
  *   data in `{}`
  * @param types
  *   the JSON types of its values
  * @param presentWith
  *   the prop values that brought it
  * @param singleValued
  *   whether each of them brought it alone; else it came with them together only
  * @param absentIn
  *   the states in whose rows it was missing, each with the reader
  * @param examplesOnly
  *   whether only the answers of MediaWiki's examples have it
  * @param zeroOrEmptySeen
  *   whether a row had it with 0 or ""
  * @param falseSeen
  *   whether any answer, an example's too, had it with `false`: then a missing key does not say
  *   false
  * @param timesSeen
  *   whether a value was a time as the API writes one
  * @param timesOnly
  *   whether all its values were, but for an empty one
  * @param matches
  *   the kinds whose seeded ids or names all its values were among
  * @param someMatches
  *   the kinds of a name that some of its texts were of, and others not
  */
final case class KeyFact(
    path: String,
    types: Set[String],
    presentWith: Set[String],
    singleValued: Boolean,
    absentIn: Vector[(String, String)],
    examplesOnly: Boolean,
    zeroOrEmptySeen: Boolean,
    falseSeen: Boolean,
    timesSeen: Boolean,
    timesOnly: Boolean,
    matches: Set[String],
    someMatches: Set[String]
)

/** What the response oracle recorded of a module, from `target/response-oracle/{path}.json`.
  *
  * @param notAnswered
  *   by reader, the prop values it got no answer for although another reader did
  * @param keys
  *   the facts of the keys under `rows`
  * @param outside
  *   the module's keys beside its rows, which a metadata file does not hold (`name` of `querypage`)
  * @param foreign
  *   the keys under `rows` that are not the module's, as those that only a prop module's baseline
  *   has
  */
final case class Recording(
    path: String,
    rows: String,
    keptRows: Int,
    notAnswered: Map[String, Set[String]],
    keys: Vector[KeyFact],
    outside: Vector[String],
    foreign: Vector[String] = Vector.empty
)

object Recording:

  /** The recording in the oracle's JSON; a [[GenerationError]] for anything else, and for a module
    * whose answer is one row, which has no place for its rows. A key that only the baseline of a
    * prop module has is the page's and is left out, as is a key outside the rows, which is another
    * module's (`query.pages[]` of an example with a generator) or the API's own.
    */
  def parse(json: String): Recording =
    try read(ujson.read(json))
    catch
      case e: GenerationError => throw e
      case NonFatal(e)        =>
        throw GenerationError(s"not a recording of the response oracle: ${Shown(e.toString)}")

  /** The facts that an older oracle did not write. */
  private val Newer = Vector("falseSeen", "timesSeen", "timesOnly", "someMatches")

  private def read(json: ujson.Value): Recording =
    val path = json("module").str
    val rows = json("rows").strOpt.getOrElse(
      throw GenerationError(s"$path: its answer is one row, which a metadata file cannot hold")
    )
    val own = texts(json("own"))
    val under = s"$rows."
    Newer.find(fact => json("keys").arr.exists(!_.obj.contains(fact))).foreach { fact =>
      throw GenerationError(s"$path: an older oracle made it, without `$fact`: record it again")
    }
    val (keys, foreign) = json("keys").arr.toVector
      .map(factOf)
      .filter(_.path.startsWith(under))
      .partition(fact => own(fact.path) || fact.examplesOnly)
    def inRows(fact: KeyFact) = fact.copy(path = fact.path.stripPrefix(under))
    Recording(
      path,
      rows,
      json("keptRows").num.toInt,
      json("notAnswered").obj.iterator.map((reader, values) => reader -> texts(values)).toMap,
      keys.map(inRows),
      own.filterNot(at => at.startsWith(under) || holds(at, rows)).toVector.sorted,
      foreign.map(inRows(_).path).sorted
    )

  /** Whether the rows are at the path or under it. */
  private def holds(path: String, rows: String): Boolean =
    path == rows || rows.startsWith(s"$path.") || rows.startsWith(s"$path[")

  private def factOf(key: ujson.Value): KeyFact =
    KeyFact(
      key("path").str,
      texts(key("types")),
      texts(key("presentWith")),
      key("singleValued").bool,
      key("absentIn").arr.toVector.map(absent => absent("state").str -> absent("reader").str),
      key("fromExamplesOnly").bool,
      key("zeroOrEmptySeen").bool,
      key("falseSeen").bool,
      key("timesSeen").bool,
      key("timesOnly").bool,
      texts(key("matches")),
      texts(key("someMatches"))
    )

  private def texts(value: ujson.Value): Set[String] = value.arr.map(_.str).toSet
