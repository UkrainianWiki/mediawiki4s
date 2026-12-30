package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.model
import ua.org.wikimedia.mediawiki4s.query.PropModule

import BindingSupport.{propForm, readObject}

/** The parameters of `prop=categoryinfo`, generated from the snapshot: none but its continuation,
  * which the engine follows.
  */
export generated.CategoryInfoParams

/** Response tier: fixed ([[model.CategoryInfo]]).
  *
  * `None` for a page that is not a category with members; a malformed `categoryinfo` fails naming
  * the key. https://www.mediawiki.org/wiki/API:Categoryinfo
  */
object CategoryInfo:

  def apply(): PropModule["categoryinfo", Option[model.CategoryInfo], Option[model.CategoryInfo]] =
    apply(CategoryInfoParams())

  def apply(
      params: CategoryInfoParams
  ): PropModule["categoryinfo", Option[model.CategoryInfo], Option[model.CategoryInfo]] =
    Prop(params)

  private final class Prop(options: CategoryInfoParams)
      extends PropModule["categoryinfo", Option[model.CategoryInfo], Option[model.CategoryInfo]]:
    def name: "categoryinfo" = "categoryinfo"

    def params: Vector[(String, ParamValue)] =
      propForm(CategoryInfoParams.meta, options.toParams)

    def decode(page: ujson.Obj): Option[model.CategoryInfo] =
      page.value.get("categoryinfo") match
        case None | Some(ujson.Null) => None
        case Some(value)             =>
          Some(readObject[model.CategoryInfo]("categoryinfo", value))

    /** The object arrives whole: on a found page its absence means a page that is not a category
      * with members; in a slice it can also mean that this answer does not carry it.
      */
    def decodeSlice(page: ujson.Obj): Option[model.CategoryInfo] = decode(page)
