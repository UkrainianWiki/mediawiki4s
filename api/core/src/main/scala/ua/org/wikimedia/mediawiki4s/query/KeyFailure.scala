package ua.org.wikimedia.mediawiki4s.query

import scala.util.control.NonFatal

/** A [[DeclaredKey]] that an answer lacks or whose value cannot be read, or a row that is not an
  * object: the places that hold the row, the key's path and the row, as
  * `backlinks: $['redirlinks'][0]: key pageid is absent in {…}`. Who decodes a list, an action's
  * answer, a selection or the rows under a key adds its name ([[KeyFailure.within]]), so a decoder
  * does not repeat it.
  *
  * @param places
  *   from the outermost: the list or the module by its name, then what it holds in the form upickle
  *   writes
  */
final private[mediawiki4s] class KeyFailure private (
    places: Vector[KeyFailure.Place],
    problem: String,
    cause: Option[Throwable]
) extends IllegalArgumentException(KeyFailure.message(places, problem), cause.orNull):

  import KeyFailure.Place

  private def within(name: String): KeyFailure = places match
    // a list's reader may have named the list already
    case Place(Some(`name`), _) +: _ => this
    case Place(None, index) +: inner => at(Place(Some(name), index) +: inner)
    case _                           => at(Place(Some(name), None) +: places)

  private def inRow(index: Int): KeyFailure = at(Place(None, Some(index)) +: places)

  private def at(outer: Vector[Place]): KeyFailure = new KeyFailure(outer, problem, Some(this))

private[mediawiki4s] object KeyFailure:

  /** A module, a list or a key, and the row's number in it; a row's number alone until what holds
    * the row adds its name.
    */
  final private case class Place(name: Option[String], index: Option[Int])

  /** `row` is the object as it is shown. */
  def absent(path: String, row: String): KeyFailure = of(s"key $path is absent in $row", None)

  def mistyped(path: String, cause: Throwable, row: String): KeyFailure =
    of(s"key $path: $cause in $row", Some(cause))

  /** `value` is what stands in the place of a row, as it is shown. */
  def notAnObject(value: String): KeyFailure = of(s"not an object: $value", None)

  private def of(problem: String, cause: Option[Throwable]): KeyFailure =
    new KeyFailure(Vector.empty, problem, cause)

  /** Runs `read`; a [[KeyFailure]] of it, by itself or as the cause of what a reader made of it,
    * fails as one that names `name` too.
    */
  def within[A](name: String)(read: => A): A = adding(read)(_.within(name))

  /** Runs `read` of the row `index` of an array, whose name [[within]] adds. */
  def row[A](index: Int)(read: => A): A =
    adding(read)(_.inRow(index))

  private def adding[A](read: => A)(place: KeyFailure => KeyFailure): A =
    try read
    catch case NonFatal(failed) => throw in(failed).fold(failed)(place)

  private def in(failed: Throwable): Option[KeyFailure] =
    Iterator
      .iterate(Option(failed))(_.flatMap(e => Option(e.getCause)))
      .takeWhile(_.isDefined)
      .flatten
      .collectFirst { case failure: KeyFailure => failure }

  private def message(places: Vector[Place], problem: String): String =
    val outer = places.headOption.flatMap(_.name)
    val inner = places.zipWithIndex.map { (place, depth) =>
      val name = place.name.filter(_ => depth > 0).fold("")(name => s"['$name']")
      name + place.index.fold("")(index => s"[$index]")
    }.mkString
    (outer ++ Option.when(inner.nonEmpty)("$" + inner) ++ Some(problem)).mkString(": ")
