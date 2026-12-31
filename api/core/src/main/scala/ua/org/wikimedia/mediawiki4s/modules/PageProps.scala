package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.query.PropModule

import BindingSupport.{answerObjectOf, propForm, requiredKey}

/** The parameters of `prop=pageprops`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Pageprops
  */
export generated.PagePropsParams

/** Response tier: fixed.
  *
  * The page properties that the wiki and its extensions keep of a page, by name, as `(pageprops:
  * Map[String, String])`: all of them, or those that `PagePropsParams.prop` names. The map is empty
  * for a page without any of them. A property that only is there (`noindex`) has an empty text.
  *
  * The server puts a page's properties into one answer (`ApiQueryPageProps::execute`), and the
  * query engine follows the continuation for the pages after it.
  * {{{
  * wiki.query
  *   .titles(Seq(PageTitle("Example")))
  *   .prop(PageProps(PagePropsParams().prop("wikibase_item")))
  *   .pages
  * }}}
  */
object PageProps:

  /** Every property. */
  def apply(): PropModule["pageprops", Map[String, String], Map[String, String]] =
    apply(PagePropsParams())

  def apply(
      params: PagePropsParams
  ): PropModule["pageprops", Map[String, String], Map[String, String]] = Prop(params)

  private final class Prop(options: PagePropsParams)
      extends PropModule["pageprops", Map[String, String], Map[String, String]]:
    def name: "pageprops" = "pageprops"

    def params: Vector[(String, ParamValue)] = propForm(PagePropsParams.meta, options.toParams)

    def decode(page: ujson.Obj): Map[String, String] =
      page.value.get(name) match
        case None | Some(ujson.Null) => Map.empty
        case Some(value)             =>
          val props = answerObjectOf(value, name)
          props.value.keys.map(key => key -> requiredKey[String](props, name, key)).toMap

    /** An absent object reads as no properties, though in a slice it can also mean that this answer
      * does not carry them.
      */
    def decodeSlice(page: ujson.Obj): Map[String, String] = decode(page)
