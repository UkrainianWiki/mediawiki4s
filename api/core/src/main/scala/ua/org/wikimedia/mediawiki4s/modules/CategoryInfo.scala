package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, PagedCall, ParamValue}
import ua.org.wikimedia.mediawiki4s.model
import ua.org.wikimedia.mediawiki4s.modules.generated.QueryParams
import ua.org.wikimedia.mediawiki4s.query.{PropModule, TitleMap}
import ua.org.wikimedia.mediawiki4s.session.UserInfo.HighMultiValueLimit
import ua.org.wikimedia.mediawiki4s.title.{CategoryForm, CategoryTitle, PageTitle}

import BindingSupport.{objectOf, propForm, readObject, wireName}

/** The parameters of `prop=categoryinfo`, generated from the snapshot: none but its continuation,
  * which the engine follows.
  */
export generated.CategoryInfoParams

/** Response tier: fixed ([[model.CategoryInfo]]).
  *
  * `None` for a page that is not a category with members; [[byNames]] tells of categories without a
  * page too. A malformed `categoryinfo` fails naming the key.
  * https://www.mediawiki.org/wiki/API:Categoryinfo
  */
object CategoryInfo:

  def apply(): PropModule["categoryinfo", Option[model.CategoryInfo], Option[model.CategoryInfo]] =
    apply(CategoryInfoParams())

  def apply(
      params: CategoryInfoParams
  ): PropModule["categoryinfo", Option[model.CategoryInfo], Option[model.CategoryInfo]] =
    Prop(params)

  /** The sizes of `categories`, each beside the name or the title it was asked by. Here a category
    * without a page has its numbers too, which a query leaves out: there its page is a
    * `PageResult.Missing`. One that the wiki's table of categories does not have, as a rule because
    * nothing was ever in it, is left out.
    *
    * One request takes 50 categories, or 500 from an account with `apihighlimits`
    * (`session.UserInfo.multiValueLimit`): split a longer list by the session's limit. For none and
    * for more than 500 the call fails inside the pager, sending nothing.
    */
  def byNames[A](categories: Seq[A])(using
      form: CategoryForm[A]
  ): PagedCall[(A, model.CategoryInfo)] =
    PagedCall(sizesRequest(categories.map(form.title))) { response =>
      val query = response.body.obj.get("query").fold(ujson.Obj())(objectOf(_, "query"))
      val sizes = query.value
        .get("pages")
        .fold(Vector.empty)(_.arr.toVector.map(objectOf(_, "page")))
        .flatMap(page => sizeOf(page).map(titleOf(page) -> _))
        .toMap
      val titles = TitleMap.fromQuery(query)
      for
        category <- categories.toVector
        size <- sizes.get(titles.resolve(form.title(category)))
      yield category -> size
    }

  private def sizesRequest(titles: Seq[CategoryTitle]): ApiRequest =
    val name = wireName(QueryParams.meta, "titles")
    if titles.isEmpty then
      throw IllegalArgumentException(
        s"$name is empty: give CategoryInfo.byNames at least one category"
      )
    if titles.size > HighMultiValueLimit then
      throw IllegalArgumentException(
        s"$name has ${titles.size} categories, at most $HighMultiValueLimit in one request: " +
          "split them over several requests"
      )
    QueryParams().pages(PageSelection.Titles(titles)).prop("categoryinfo").toRequest

  /** Of the page set's own object, the answer of no module that id-keys.tsv could name. */
  private def titleOf(page: ujson.Obj): PageTitle =
    PageTitle(page("title").str) // scalafix:ok NoHandReadId

  private def sizeOf(page: ujson.Obj): Option[model.CategoryInfo] =
    page.value.get("categoryinfo") match
      case None | Some(ujson.Null) => None
      case Some(value)             => Some(readObject[model.CategoryInfo]("categoryinfo", value))

  private final class Prop(options: CategoryInfoParams)
      extends PropModule["categoryinfo", Option[model.CategoryInfo], Option[model.CategoryInfo]]:
    def name: "categoryinfo" = "categoryinfo"

    def params: Vector[(String, ParamValue)] =
      propForm(CategoryInfoParams.meta, options.toParams)

    def decode(page: ujson.Obj): Option[model.CategoryInfo] = sizeOf(page)

    /** The object arrives whole: on a found page its absence means a page that is not a category
      * with members; in a slice it can also mean that this answer does not carry it.
      */
    def decodeSlice(page: ujson.Obj): Option[model.CategoryInfo] = decode(page)
