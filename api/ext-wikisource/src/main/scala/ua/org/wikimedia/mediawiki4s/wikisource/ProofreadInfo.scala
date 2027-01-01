package ua.org.wikimedia.mediawiki4s.wikisource

import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.api.{ApiCall, ApiRequest, ApiResponse}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.{BindingSupport, ModuleUnavailable}
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, KeyFailure}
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
  private val PageNamespace = "page"
  private val WorkNamespace = "index"

  private[mediawiki4s] val PageNamespaceKey: DeclaredKey[Namespace] =
    DeclaredKey[Namespace](s"$Namespaces.$PageNamespace.id")
  private[mediawiki4s] val WorkNamespaceKey: DeclaredKey[Namespace] =
    DeclaredKey[Namespace](s"$Namespaces.$WorkNamespace.id")
  private[mediawiki4s] val CategoryKey: DeclaredKey[CategoryName] =
    DeclaredKey[CategoryName](s"$Levels[].category")

  def apply(): ApiCall[ProofreadSetup] =
    import ProofreadInfoParams.Prop
    val meta = ProofreadInfoParams.meta
    val params = ProofreadInfoParams().prop(Prop.Namespaces, Prop.Qualitylevels).toParams
    ApiCall(ApiRequest("query", ("meta" -> Single(meta.name)) +: params))(response =>
      KeyFailure.within(meta.name)(decode(response))
    )

  private def decode(response: ApiResponse): ProofreadSetup =
    ModuleUnavailable.check(ProofreadInfoParams.meta, response)
    val query = answerOf(response, "query")
    val namespaces = objectOf(requiredKey[ujson.Value](query, "query", Namespaces), Namespaces)
    def namespace(of: String, id: DeclaredKey[Namespace]): Namespace =
      id.required(objectOf(requiredKey[ujson.Value](namespaces, Namespaces, of), of))
    val levels = requiredKey[ujson.Value](query, "query", Levels) match
      case ujson.Arr(items) => items.toVector.map(objectOf(_, Levels))
      case _                => throw IllegalArgumentException(s"$Levels is not an array")
    ProofreadSetup(
      pageNamespace = namespace(PageNamespace, PageNamespaceKey),
      workNamespace = namespace(WorkNamespace, WorkNamespaceKey),
      categories = levels.map { row =>
        requiredKey[PageLevel](row, Levels, "id") ->
          CategoryKey.required(row)
      }.toMap
    )
