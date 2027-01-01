package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.model.CategoryMember
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, GeneratorModule, ListModule}
import ua.org.wikimedia.mediawiki4s.title.{CategoryForm, PageRef}
import upickle.default.reader

import BindingSupport.sized

/** The parameters of `list=categorymembers`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Categorymembers
  */
export generated.CategoryMembersParams

/** Response tier: fixed (`model.CategoryMember`).
  *
  * One value is a `list=categorymembers` call for `wiki.pager` and the page set of
  * `wiki.query.generator`.
  */
object CategoryMembers:

  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = CategoryMember.keys

  private val members = reader[CategoryMember]

  /** `cmlimit=max` is sent unless `params` set a limit. */
  def apply(params: CategoryMembersParams): ListModule[CategoryMember] & GeneratorModule =
    val meta = CategoryMembersParams.meta
    ListModule.generator(meta.name, sized(meta, params.toParams))(_.transform(members))

  /** The members of `category`, given by its name or its title and sent as its title,
    * `cmlimit=max`.
    */
  def apply[A](category: A)(using
      form: CategoryForm[A]
  ): ListModule[CategoryMember] & GeneratorModule =
    apply(CategoryMembersParams(PageRef.category(category)))
