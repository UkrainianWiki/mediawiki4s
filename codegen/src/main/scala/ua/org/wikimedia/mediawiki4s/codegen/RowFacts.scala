package ua.org.wikimedia.mediawiki4s.codegen

import scala.util.control.NonFatal

/** What made-up rows showed of one key, when they ran through the code of MediaWiki that writes it.
  *
  * @param path
  *   its path under the rows, as in [[KeyFact]]
  * @param types
  *   the JSON types of its values, `time` for a text that is a time
  * @param missing
  *   whether a possible row lacked it, for a reader who may ask for it; of a nested key, whether
  *   its parent did
  * @param zero
  *   whether it was 0 in a possible row
  * @param empty
  *   whether it was `""` in one
  * @param isNull
  *   whether it was null in one
  * @param falseSeen
  *   whether it was `false` in one
  * @param onlyImpossible
  *   which of these only rows had that no wiki can have
  * @param parts
  *   what brings it whole, as [[Props]]; empty when no prop values that were asked for did
  * @param partly
  *   the prop values that brought it in some of the rows that have it
  * @param needs
  *   the parameters of the request, beside the prop values, without which no row had it
  * @param kinds
  *   the kinds of the columns that its value comes from
  * @param columns
  *   these columns, as `{table}.{column}`
  */
final case class RowKey(
    path: String,
    types: Set[String],
    missing: Boolean,
    zero: Boolean,
    empty: Boolean,
    isNull: Boolean,
    falseSeen: Boolean,
    onlyImpossible: Vector[String],
    parts: Vector[Vector[String]],
    partly: Set[String],
    needs: Vector[String],
    kinds: Set[String],
    columns: Vector[String]
)

/** What the rows tool (`scripts/binding-rows.sh facts`) wrote of a module, from
  * `target/binding-rows/{path}.json`.
  *
  * @param mediawiki
  *   the version whose code ran
  * @param covered
  *   whether every statement and both outcomes of every condition of the row code ran, but for the
  *   lines that the module's file names with a reason
  * @param onlyImpossible
  *   the keys that only rows had that no wiki can have
  */
final case class RowFacts(
    path: String,
    rows: String,
    mediawiki: String,
    covered: Boolean,
    onlyImpossible: Vector[String],
    keys: Vector[RowKey]
)

object RowFacts:

  /** The JSON type that the tool gives a text which is a time. */
  val Time: String = "time"

  private val JsonTypes =
    Set("array", "boolean", "float", "integer", "object", "string", Time)

  private val Kinds = IdKeys.Kinds + BindingFile.Time

  /** The facts in the tool's JSON; a [[GenerationError]] for anything else, and for facts of no
    * row.
    */
  def parse(json: String): RowFacts =
    try read(ujson.read(json))
    catch
      case e: GenerationError => throw e
      case NonFatal(e)        =>
        throw GenerationError(s"not the facts of the rows tool: ${Shown(e.toString)}")

  private def read(json: ujson.Value): RowFacts =
    val path = json("path").str
    if json("counts")("possible").num == 0 then throw GenerationError(s"$path: no possible row ran")
    val keys = json("keys").arr.toVector.map(keyOf(path, _))
    if keys.isEmpty then throw GenerationError(s"$path: the rows have no key")
    RowFacts(
      path,
      json("rows").str,
      json("mediawiki").str,
      isCovered(json("coverage")),
      texts(json("onlyImpossible")),
      keys
    )

  /** That nothing was counted shows nothing: a module without one statement has no row code. */
  private def isCovered(coverage: ujson.Value): Boolean =
    def whole(what: String): Boolean = coverage(what).arr.toVector.map(_.num.toInt) match
      case Vector(ran, all) => ran == all
      case _                => false
    coverage("never").arr.isEmpty && whole("statements") && whole("outcomes") &&
    coverage("statements").arr.exists(_.num > 0)

  private def keyOf(module: String, key: ujson.Value): RowKey =
    val path = key("path").str
    def known(what: String, member: String, all: Set[String]): Set[String] =
      val found = texts(key(member)).toSet
      (found -- all).headOption.foreach { other =>
        throw GenerationError(s"$module: ${Shown(path)}: unknown $what ${Shown.quoted(other)}")
      }
      found
    RowKey(
      path,
      known("JSON type", "types", JsonTypes),
      key("missing").bool,
      key("zero").bool,
      key("empty").bool,
      key("null").bool,
      key("falseSeen").bool,
      texts(key("onlyImpossible")),
      key("parts").arr.toVector.map(texts),
      key("partly").obj.keySet.toSet,
      texts(key("with")),
      known("kind", "kinds", Kinds),
      texts(key("columns"))
    )

  private def texts(value: ujson.Value): Vector[String] = value.arr.toVector.map(_.str)
