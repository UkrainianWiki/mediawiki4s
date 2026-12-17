package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.PagedCall
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single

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
      build: () => Vector[(String, ParamValue)],
      item: ujson.Value => A
  ) extends ListModule[A]:
    def params: Vector[(String, ParamValue)] = build()
    def request: ApiRequest = ApiRequest("query", ("list" -> Single(name)) +: params)
    def decodeBatch(response: ApiResponse): Vector[A] =
      response.body.obj
        .get("query")
        .flatMap(_.obj.get(name))
        .map {
          case ujson.Arr(items) => items.iterator.map(item).toVector
          case ujson.Null       => Vector.empty
          case _ => throw new IllegalArgumentException(s"query.$name is not an array")
        }
        .getOrElse(Vector.empty)

  /** `params` is evaluated on every access. */
  def apply[A](name: String, params: => Vector[(String, ParamValue)])(
      item: ujson.Value => A
  ): ListModule[A] = Impl(name, () => params, item)

  def generator[A](name: String, params: => Vector[(String, ParamValue)])(
      item: ujson.Value => A
  ): ListModule[A] & GeneratorModule =
    new Impl[A](name, () => params, item) with GeneratorModule:
      def generatorParams: Vector[(String, ParamValue)] =
        ("generator" -> Single(this.name)) +: this.params.map((k, v) => ("g" + k) -> v)
