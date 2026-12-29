package ua.org.wikimedia.mediawiki4s.wikibase

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.query.PropModule
import ua.org.wikimedia.mediawiki4s.wikibase.model.UsedEntity

import BindingSupport.*

/** The parameters of `prop=wbentityusage` (Wikibase's client, on the wikis that show what is in the
  * items), generated from the Wikibase snapshot.
  * https://www.mediawiki.org/wiki/Special:MyLanguage/Wikibase/API#wbentityusage
  */
export generated.WbEntityUsageParams

/** Response tier: fixed ([[UsedEntity]]).
  *
  * The items and properties that a page took something from when the wiki last rendered it, and
  * what, in a page's row as `(wbentityusage: Vector[UsedEntity])`; none for a page that takes
  * nothing and for one that is not there. `limit` defaults to `max`; the query engine follows the
  * continuation and joins an entity that was cut in two. On a wiki that takes nothing from Wikibase
  * the query fails with `ModuleUnavailable("query+wbentityusage")`.
  *
  * The rows are decided from `ApiPropsEntityUsage::formatResult` (REL1_47). By that source the wiki
  * leaves out, and does not tell, the rows of an answer's last page when they no longer fit in an
  * answer that is nearly full. The address of an entity (`wbeuprop=url`) is not read.
  * {{{
  * wiki.query.titles(Seq(PageTitle("Example"))).prop(WbEntityUsage()).pages
  * }}}
  */
object WbEntityUsage:

  def apply(): PropModule["wbentityusage", Vector[UsedEntity], Vector[UsedEntity]] =
    apply(WbEntityUsageParams())

  def apply(
      params: WbEntityUsageParams
  ): PropModule["wbentityusage", Vector[UsedEntity], Vector[UsedEntity]] = Prop(params)

  private final class Prop(options: WbEntityUsageParams)
      extends PropModule["wbentityusage", Vector[UsedEntity], Vector[UsedEntity]]:
    def name: "wbentityusage" = "wbentityusage"

    def params: Vector[(String, ParamValue)] =
      val meta = WbEntityUsageParams.meta
      propForm(meta, sized(meta, options.toParams))

    def decode(page: ujson.Obj): Vector[UsedEntity] =
      page.value
        .get(name)
        .filter(_ != ujson.Null)
        .fold(Vector.empty): value =>
          objectOf(value, name).value.iterator
            .map: (id, used) =>
              UsedEntity(id, requiredKey[Vector[String]](objectOf(used, name), name, "aspects"))
            .toVector

    /** The rows of one answer, which may hold a part of them. */
    def decodeSlice(page: ujson.Obj): Vector[UsedEntity] = decode(page)
