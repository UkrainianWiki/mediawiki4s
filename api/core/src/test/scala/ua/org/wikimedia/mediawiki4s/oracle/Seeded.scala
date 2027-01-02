package ua.org.wikimedia.mediawiki4s.oracle

import java.time.{Duration, Instant}

import ua.org.wikimedia.mediawiki4s.oracle.scan.SeedGap

final case class StateId(name: String)

object StateId:
  /** The state of a module without seeded rows (siteinfo). */
  val Unconditional: StateId = StateId("unconditional")

object Seeded:
  /** The id MediaWiki sends for none. */
  val NoId = 0L

  /** The names of the kinds the seeding knows values of ([[Seeded.kinds]]). */
  val PageIds = "PageId"
  val UserIds = "UserId"
  val BlockIds = "BlockId"
  val RevisionIds = "RevisionId"
  val LogIds = "LogId"
  val ChangeIds = "RecentChangeId"
  val Titles = "PageTitle"
  val FileNames = "FileName"
  val UserNames = "UserName"

  /** The kinds whose values are names and not numbers. */
  val NameKinds: Set[String] = Set(Titles, FileNames, UserNames)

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

  /** `kept` (the `rows` of `original` filtered, every array above the rows mapped element by
    * element) without the elements of an array above the rows that held rows in `original` and hold
    * none in `kept`: a page container of `query.allrevisions[]` whose revisions were all another
    * run's is no row of this run, and its keys (`pageid`, `title`) are not this run's.
    */
  def pruneEmptied(original: ujson.Value, kept: ujson.Value, rows: KeyPath): ujson.Value =
    prune(original, kept, rows.segments.filterNot(_ == KeyPath.Elements))

  private def prune(original: ujson.Value, kept: ujson.Value, keys: Vector[String]): ujson.Value =
    (original, kept, keys.headOption) match
      case (ujson.Arr(before), ujson.Arr(after), Some(_)) =>
        ujson.Arr.from(
          before.iterator
            .zip(after.iterator)
            .filterNot((was, now) => rowCount(was, keys) > 0 && rowCount(now, keys) == 0)
            .map((was, now) => prune(was, now, keys))
            .toVector
        )
      case (ujson.Obj(before), ujson.Obj(after), Some(key)) =>
        (before.get(key), after.get(key)) match
          case (Some(was), Some(now)) =>
            ujson.Obj.from(
              after.iterator.map((name, child) =>
                name -> (if name == key then prune(was, now, keys.drop(1)) else child)
              )
            )
          case _ => kept
      case _ => kept

  /** How many rows the value holds under `keys` (the rows path without its "[]" segments). */
  private def rowCount(value: ujson.Value, keys: Vector[String]): Int =
    (value, keys.headOption) match
      case (ujson.Arr(items), None)       => items.size
      case (ujson.Arr(items), Some(_))    => items.iterator.map(rowCount(_, keys)).sum
      case (ujson.Obj(fields), Some(key)) => fields.get(key).fold(0)(rowCount(_, keys.drop(1)))
      case _                              => 0

/** One of the seeding's waits for the wiki ([[Seeder.awaitNone]]): its kind and how long it took.
  */
final case class Waited(kind: String, took: Duration)

/** What a run seeded: its prefix and how to tell a row's state.
  *
  * @param started
  *   when the seeding started: the lists that hold every run's rows (`logevents`, `recentchanges`,
  *   `allrevisions`) and the editor's (`usercontribs`, `alldeletedrevisions`) are read back to
  *   this, less [[Seeder.ClockMargin]] for the wiki's clock, so that a container seeded many times
  *   answers them no longer
  * @param waits
  *   the seeding's waits for the wiki, in order, which the report sums by kind
  * @param gaps
  *   the steps a tolerant seeding skipped, in order ([[scan.SeedAttempts]]); none when strict
  * @param ids
  *   the ids of what the run made or used that label no row, by the name of their kind (`PageId`,
  *   `UserId`, `BlockId`, and `RevisionId` for the revisions the wiki wrote itself, as a protection
  *   does)
  * @param accounts
  *   the names of the accounts the seeding used, its admin's and its watcher's too
  */
final case class Seeded(
    run: String,
    prefix: String,
    titles: Map[String, StateId],
    revisions: Map[Long, StateId],
    logs: Map[Long, StateId],
    changes: Map[Long, StateId],
    users: Map[String, StateId],
    targets: Map[StateId, Vector[String]],
    started: Instant,
    waits: Vector[Waited] = Vector.empty,
    gaps: Vector[SeedGap] = Vector.empty,
    ids: Map[String, Set[Long]] = Map.empty,
    accounts: Set[String] = Set.empty
):

  /** The seeded ids and names by the name of their kind (`query.ValueKind.Names`), as texts. */
  def kinds: Map[String, Set[String]] =
    val files =
      titles.keySet.filter(_.startsWith(Seeder.FilePrefix)).map(_.drop(Seeder.FilePrefix.length))
    val numbers = ids ++ Map(
      Seeded.RevisionIds -> (revisions.keySet ++ ids.getOrElse(Seeded.RevisionIds, Set.empty)),
      Seeded.LogIds -> logs.keySet,
      Seeded.ChangeIds -> changes.keySet
    )
    numbers.map((kind, known) => kind -> known.map(_.toString)) ++ Map(
      Seeded.Titles -> titles.keySet,
      // A file list gives a name as the database has it, with underscores.
      Seeded.FileNames -> (files ++ files.map(_.replace(' ', '_'))),
      Seeded.UserNames -> accounts
    )

  /** How far back the lists of every run's rows are read: [[started]] less [[Seeder.ClockMargin]].
    */
  def since: Instant = started.minus(Seeder.ClockMargin)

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

  /** Drops every element of the arrays at `rows` whose stateOf is None, then every element of an
    * array above them whose rows it emptied ([[Seeded.pruneEmptied]]).
    */
  def keep(body: ujson.Value, rows: KeyPath): ujson.Value =
    Seeded.pruneEmptied(
      body,
      rewrite(ujson.copy(body), rows.segments.filterNot(_ == KeyPath.Elements)),
      rows
    )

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
