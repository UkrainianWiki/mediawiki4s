package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single

/** Modules and responses for the query engine's offline tests. */
object QueryTestKit:

  /** A prop module named `name`: sends `{name}x=1`, reads the page's array `name`, merges with
    * `++`.
    */
  def counter[Name <: String & Singleton](
      name: Name,
      pageLimit: Option[Int] = None
  ): PropModule[Name, Vector[Int]] =
    val limit = pageLimit
    val moduleName = name
    new PropModule[Name, Vector[Int]]:
      def name: Name = moduleName
      def params: Vector[(String, ParamValue)] = Vector(s"${moduleName}x" -> Single("1"))
      def decode(page: ujson.Obj): Vector[Int] =
        page.value
          .get(moduleName)
          .collect { case ujson.Arr(items) => items.iterator.map(_.num.toInt).toVector }
          .getOrElse(Vector.empty)
      def merge(earlier: Vector[Int], later: Vector[Int]): Vector[Int] = earlier ++ later
      override def pageLimit: Option[Int] = limit

  /** A [[counter]] that declines its continuation keys `declined`. */
  def decliner[Name <: String & Singleton](
      name: Name,
      declined: Set[String]
  ): PropModule[Name, Vector[Int]] =
    val base = counter(name)
    new PropModule[Name, Vector[Int]]:
      def name: Name = base.name
      def params: Vector[(String, ParamValue)] = base.params
      def decode(page: ujson.Obj): Vector[Int] = base.decode(page)
      def merge(earlier: Vector[Int], later: Vector[Int]): Vector[Int] = base.merge(earlier, later)
      override def declinedContinuation: Set[String] = declined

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
