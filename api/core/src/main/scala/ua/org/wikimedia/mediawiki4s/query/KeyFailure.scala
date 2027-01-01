package ua.org.wikimedia.mediawiki4s.query

import scala.util.control.NonFatal

/** A [[DeclaredKey]] that an answer lacks or whose value cannot be read: the places that hold the
  * row, the key's path and the row, as `move: key to is absent in {…}`. Who decodes a list, an
  * action's answer or the rows under a key adds its name ([[KeyFailure.within]]), so a decoder does
  * not repeat it.
  *
  * @param places
  *   from the outermost: the list or the module, then what it holds in the form upickle writes
  *   (`$['redirlinks'][0]`)
  */
final private[mediawiki4s] class KeyFailure private (
    places: Vector[KeyFailure.Place],
    problem: String,
    cause: Option[Throwable]
) extends IllegalArgumentException(KeyFailure.message(places, problem), cause.orNull):

  private def within(place: KeyFailure.Place): KeyFailure =
    // a list's reader may have named the list already
    if places.headOption.exists(_.name == place.name) then this
    else new KeyFailure(place +: places, problem, Some(this))

private[mediawiki4s] object KeyFailure:

  /** A module, a list or a key, and the row's number in it. */
  final private case class Place(name: String, index: Option[Int])

  /** `row` is the object as it is shown. */
  def absent(path: String, row: String): KeyFailure =
    new KeyFailure(Vector.empty, s"key $path is absent in $row", None)

  def mistyped(path: String, cause: Throwable, row: String): KeyFailure =
    new KeyFailure(Vector.empty, s"key $path: $cause in $row", Some(cause))

  /** Runs `read`; a [[KeyFailure]] of it, by itself or as the cause of what a reader made of it,
    * fails as one that names `name` too.
    */
  def within[A](name: String)(read: => A): A = within(name, None)(read)

  /** [[within]] for the row `index` of the array `name`. */
  def within[A](name: String, index: Option[Int])(read: => A): A =
    try read
    catch case NonFatal(failed) => throw in(failed).fold(failed)(_.within(Place(name, index)))

  private def in(failed: Throwable): Option[KeyFailure] =
    Iterator
      .iterate(Option(failed))(_.flatMap(e => Option(e.getCause)))
      .takeWhile(_.isDefined)
      .flatten
      .collectFirst { case failure: KeyFailure => failure }

  private def message(places: Vector[Place], problem: String): String =
    val inner = places.drop(1).map { place =>
      s"['${place.name}']${place.index.fold("")(i => s"[$i]")}"
    }
    val path = Option.when(inner.nonEmpty)(inner.mkString("$", "", ""))
    (places.headOption.map(_.name) ++ path ++ Some(problem)).mkString(": ")
