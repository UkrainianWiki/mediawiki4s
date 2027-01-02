package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse, PagedCall, ParamValue}

/** A `list=` module as the query engine sees it. */
trait ListModule[A] extends PagedCall[A]:
  def name: String
  def params: Vector[(String, ParamValue)]

/** A list module that can also act as `generator=`. */
trait GeneratorModule:
  def generatorParams: Vector[(String, ParamValue)]

object ListModule:

  private class Impl[A](
      val name: String,
      below: Vector[String],
      build: () => Vector[(String, ParamValue)],
      item: ujson.Value => A
  ) extends ListModule[A]:
    def params: Vector[(String, ParamValue)] = build()
    def request: ApiRequest = ApiRequest("query", ("list" -> Single(name)) +: params)
    def decodeBatch(response: ApiResponse): Vector[A] =
      val path = (name +: below).mkString(".")
      val answer = response.body.obj.get("query").flatMap(_.obj.get(name))
      // What holds the rows may be null, as the rows may: there are none.
      val rows = below.foldLeft(answer) { (holder, key) =>
        holder.filter(_ != ujson.Null).flatMap {
          case obj: ujson.Obj => obj.value.get(key)
          case _              =>
            throw new IllegalArgumentException(s"query.$path: what holds $key is not an object")
        }
      }
      rows
        .map {
          case ujson.Arr(items) => KeyFailure.within(path)(items.iterator.map(item).toVector)
          case ujson.Null       => Vector.empty
          case _ => throw new IllegalArgumentException(s"query.$path is not an array")
        }
        .getOrElse(Vector.empty)

  /** `params` is evaluated on every access. */
  def apply[A](name: String, params: => Vector[(String, ParamValue)])(
      item: ujson.Value => A
  ): ListModule[A] = below(name, Vector.empty, params)(item)

  /** A list whose rows are not under its name but at the keys `below` it
    * (`query.querypage.results[]`).
    */
  private[mediawiki4s] def below[A](
      name: String,
      below: Vector[String],
      params: => Vector[(String, ParamValue)]
  )(item: ujson.Value => A): ListModule[A] = Impl(name, below, () => params, item)

  def generator[A](name: String, params: => Vector[(String, ParamValue)])(
      item: ujson.Value => A
  ): ListModule[A] & GeneratorModule = generatorBelow(name, Vector.empty, params)(item)

  /** [[below]] of a module that can also act as `generator=`. */
  private[mediawiki4s] def generatorBelow[A](
      name: String,
      below: Vector[String],
      params: => Vector[(String, ParamValue)]
  )(item: ujson.Value => A): ListModule[A] & GeneratorModule =
    new Impl[A](name, below, () => params, item) with GeneratorModule:
      def generatorParams: Vector[(String, ParamValue)] =
        ("generator" -> Single(this.name)) +: this.params.map((k, v) => ("g" + k) -> v)
