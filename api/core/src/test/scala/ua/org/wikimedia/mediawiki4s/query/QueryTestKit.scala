package ua.org.wikimedia.mediawiki4s.query

import scala.collection.mutable.ArrayBuffer

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single

/** Modules and responses for the query engine's offline tests. */
object QueryTestKit:

  /** A prop module named `name`: sends `{name}x=1`, reads the page's array `name` (the same for a
    * found page and a slice).
    */
  def counter[Name <: String & Singleton](
      name: Name,
      pageLimit: Option[Int] = None
  ): PropModule[Name, Vector[Int], Vector[Int]] =
    val limit = pageLimit
    val moduleName = name
    new PropModule[Name, Vector[Int], Vector[Int]]:
      def name: Name = moduleName
      def params: Vector[(String, ParamValue)] = Vector(s"${moduleName}x" -> Single("1"))
      def decode(page: ujson.Obj): Vector[Int] =
        page.value
          .get(moduleName)
          .collect { case ujson.Arr(items) => items.iterator.map(_.num.toInt).toVector }
          .getOrElse(Vector.empty)
      def decodeSlice(page: ujson.Obj): Vector[Int] = decode(page)
      override def pageLimit: Option[Int] = limit

  /** A [[counter]] that declines its continuation keys `declined`. */
  def decliner[Name <: String & Singleton](
      name: Name,
      declined: Set[String]
  ): PropModule[Name, Vector[Int], Vector[Int]] =
    val base = counter(name)
    new PropModule[Name, Vector[Int], Vector[Int]]:
      def name: Name = base.name
      def params: Vector[(String, ParamValue)] = base.params
      def decode(page: ujson.Obj): Vector[Int] = base.decode(page)
      def decodeSlice(page: ujson.Obj): Vector[Int] = base.decodeSlice(page)
      override def declinedContinuation: Set[String] = declined

  /** Which decoder of a [[Recording]] module ran. */
  enum Ran:
    case Decoded, Sliced

  /** A prop module named `recording` that sends nothing of its own and keeps every page object that
    * `decode` and `decodeSlice` get, in order; each gives the [[Ran]] marker of its own. `decode`
    * fails with `IllegalArgumentException("x is absent")` for a page `failsOn` holds.
    */
  final class Recording(failsOn: ujson.Obj => Boolean) extends PropModule["recording", Ran, Ran]:
    private val decodedPages = ArrayBuffer.empty[ujson.Obj]
    private val slicedPages = ArrayBuffer.empty[ujson.Obj]

    def name: "recording" = "recording"
    def params: Vector[(String, ParamValue)] = Vector.empty

    def decode(page: ujson.Obj): Ran = synchronized {
      decodedPages += page
      if failsOn(page) then throw IllegalArgumentException("x is absent")
      Ran.Decoded
    }

    def decodeSlice(page: ujson.Obj): Ran = synchronized {
      slicedPages += page
      Ran.Sliced
    }

    def decoded: Vector[ujson.Obj] = synchronized(decodedPages.toVector)
    def sliced: Vector[ujson.Obj] = synchronized(slicedPages.toVector)

  object Recording:
    /** A module whose `decode` never fails. */
    def apply(): Recording = new Recording(_ => false)

  /** generator=links, gpllimit=max. */
  val links: GeneratorModule =
    ListModule.generator("links", Vector("pllimit" -> Single("max")))(_("title").str)

  /** A complete response with one found page per title (page ids counting from 1) and, for
    * `invalid`, one invalid title.
    */
  def pagesJson(found: Seq[String], invalid: Option[String] = None): String =
    val pages = found.zipWithIndex.map((title, i) =>
      ujson.Obj("pageid" -> (i + 1), "ns" -> 0, "title" -> title)
    ) ++ invalid.map(title =>
      ujson.Obj(
        "title" -> title,
        "invalidreason" -> ujson.Obj("code" -> "title-invalid-characters", "text" -> "bad title"),
        "invalid" -> true
      )
    )
    ujson.write(ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj("pages" -> pages)))
