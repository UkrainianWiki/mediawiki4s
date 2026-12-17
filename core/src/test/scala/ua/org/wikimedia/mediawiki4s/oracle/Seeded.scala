package ua.org.wikimedia.mediawiki4s.oracle

final case class StateId(name: String)

object StateId:
  /** The state of a module without seeded rows (siteinfo). */
  val Unconditional: StateId = StateId("unconditional")

object Seeded:
  /** The id MediaWiki sends for none. */
  val NoId = 0L

/** What a run seeded: its prefix and how to tell a row's state. */
final case class Seeded(
    run: String,
    prefix: String,
    titles: Map[String, StateId],
    revisions: Map[Long, StateId],
    logs: Map[Long, StateId],
    users: Map[String, StateId],
    targets: Map[StateId, Vector[String]]
):

  /** By revid, then logid, then title, then user or name: the first of these keys the row has
    * decides. A `revid` or `logid` of 0 stands for none (a log row of recentchanges has `revid` 0
    * beside its `logid`) and is passed over. None for a row the run did not seed.
    */
  def stateOf(row: ujson.Obj): Option[StateId] =
    val fields = row.value
    def number(key: String): Option[Long] =
      fields.get(key).collect { case ujson.Num(n) => n.toLong }
    def text(key: String): Option[String] = fields.get(key).collect { case ujson.Str(s) => s }
    def identifies(key: String): Boolean =
      fields.contains(key) && !number(key).contains(Seeded.NoId)
    if identifies("revid") then number("revid").flatMap(revisions.get)
    else if identifies("logid") then number("logid").flatMap(logs.get)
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
