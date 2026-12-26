package ua.org.wikimedia.mediawiki4s.wikisource

import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.api.{ApiCall, ApiRequest, ApiResponse}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.{BindingSupport, ModuleUnavailable}
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace}
import ua.org.wikimedia.mediawiki4s.wikisource.model.ProofreadSetup

import BindingSupport.{answerOf, objectOf, requiredKey}
import WikisourceReaders.given

/** The parameters of `meta=proofreadinfo` (ProofreadPage), generated from the Wikisource snapshot.
  * https://www.mediawiki.org/wiki/Extension:ProofreadPage
  */
export generated.ProofreadInfoParams

/** Response tier: fixed (`model.ProofreadSetup`).
  *
  * The namespaces of a wiki's scanned pages and works, and the categories of the levels. It asks
  * for both parts whatever the wiki's default is, so it has no form that takes params. On a wiki
  * without ProofreadPage the call fails with `ModuleUnavailable("query+proofreadinfo")`.
  * {{{
  * wiki.call(ProofreadInfo()).pageNamespace
  * }}}
  */
object ProofreadInfo:

  private val Namespaces = "proofreadnamespaces"
  private val Levels = "proofreadqualitylevels"

  def apply(): ApiCall[ProofreadSetup] =
    import ProofreadInfoParams.Prop
    val meta = ProofreadInfoParams.meta
    val params = ProofreadInfoParams().prop(Prop.Namespaces, Prop.Qualitylevels).toParams
    ApiCall(ApiRequest("query", ("meta" -> Single(meta.name)) +: params))(decode)

  private def decode(response: ApiResponse): ProofreadSetup =
    ModuleUnavailable.check(ProofreadInfoParams.meta, response)
    val query = answerOf(response, "query")
    val namespaces = objectOf(requiredKey[ujson.Value](query, "query", Namespaces), Namespaces)
    def namespace(of: String): Namespace =
      val row = objectOf(requiredKey[ujson.Value](namespaces, Namespaces, of), of)
      requiredKey[Namespace](row, of, "id")
    val levels = requiredKey[ujson.Value](query, "query", Levels) match
      case ujson.Arr(items) => items.toVector.map(objectOf(_, Levels))
      case _                => throw IllegalArgumentException(s"$Levels is not an array")
    ProofreadSetup(
      pageNamespace = namespace("page"),
      workNamespace = namespace("index"),
      categories = levels.map { row =>
        requiredKey[PageLevel](row, Levels, "id") ->
          requiredKey[CategoryName](row, Levels, "category")
      }.toMap
    )
