package ua.org.wikimedia.mediawiki4s.oracle

final case class StateId(name: String)

object StateId:
  /** The state of a module without seeded rows (siteinfo). */
  val Unconditional: StateId = StateId("unconditional")

object Seeded:
  /** The id MediaWiki sends for none. */
  val NoId = 0L

  /** The key under which the observer writes a row's state when the row cannot tell it itself (its
    * identity came from a shadow request); never a key of the server's.
    */
  val StateKey = "oracle:state"

  /** The body without [[StateKey]], at any depth: what the server sent. */
  def strip(body: ujson.Value): ujson.Value = body match
    case ujson.Obj(fields) =>
      ujson.Obj.from(fields.iterator.collect {
        case (key, value) if key != StateKey => key -> strip(value)
      })
    case ujson.Arr(items) => ujson.Arr.from(items.map(strip))
    case other            => other

/** What a run seeded: its prefix and how to tell a row's state. */
final case class Seeded(
    run: String,
    prefix: String,
    titles: Map[String, StateId],
    revisions: Map[Long, StateId],
    logs: Map[Long, StateId],
    changes: Map[Long, StateId],
    users: Map[String, StateId],
    targets: Map[StateId, Vector[String]]
):

  /** The state written under [[Seeded.StateKey]] first; then by revid, then logid, then rcid (a row
    * of recentchanges, `changes`), then title, then user or name: the first of these keys the row
    * has decides. A `revid`, `logid` or `rcid` of 0 stands for none (a log row of recentchanges has
    * `revid` 0 beside its `logid`, and only `rcid` when its action is hidden from the reader) and
    * is passed over. None for a row the run did not seed.
    */
  def stateOf(row: ujson.Obj): Option[StateId] =
    val fields = row.value
    def number(key: String): Option[Long] =
      fields.get(key).collect { case ujson.Num(n) => n.toLong }
    def text(key: String): Option[String] = fields.get(key).collect { case ujson.Str(s) => s }
    def identifies(key: String): Boolean =
      fields.contains(key) && !number(key).contains(Seeded.NoId)
    if fields.contains(Seeded.StateKey) then text(Seeded.StateKey).map(StateId(_))
    else if identifies("revid") then number("revid").flatMap(revisions.get)
    else if identifies("logid") then number("logid").flatMap(logs.get)
    else if identifies("rcid") then number("rcid").flatMap(changes.get)
    else if fields.contains("title") then text("title").flatMap(titles.get)
    else if fields.contains("user") then text("user").flatMap(users.get)
    else if fields.contains("name") then text("name").flatMap(users.get)
    else None

  /** Drops every element of the arrays at `rows` whose stateOf is None. */
  def keep(body: ujson.Value, rows: KeyPath): ujson.Value =
    rewrite(ujson.copy(body), rows.segments.filterNot(_ == KeyPath.Elements))

  private def rewrite(value: ujson.Value, keys: Vector[String]): ujson.Value =
    (value, keys.headOption) match
      case (ujson.Arr(items), None) =>
        ujson.Arr.from(items.filter {
          case obj: ujson.Obj => stateOf(obj).isDefined
          case _              => true
        })
      case (ujson.Arr(items), Some(_)) => ujson.Arr.from(items.map(rewrite(_, keys)))
      case (ujson.Obj(fields), Some(key)) if fields.contains(key) =>
        ujson.Obj.from(
          fields.map((name, child) =>
            name -> (if name == key then rewrite(child, keys.drop(1)) else child)
          )
        )
      case _ => value
