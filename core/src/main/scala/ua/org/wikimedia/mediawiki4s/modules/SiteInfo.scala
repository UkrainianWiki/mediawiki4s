package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.title

/** The parameters of `meta=siteinfo`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Siteinfo
  */
export generated.SiteInfoParams

/** Response tier: fixed (`title.SiteInfo`). */
object SiteInfo:

  val DefaultProps: Seq[String] =
    Seq("general", "namespaces", "namespacealiases", "interwikimap", "extensions")

  def apply(params: SiteInfoParams): ApiCall[title.SiteInfo] =
    ApiCall(ApiRequest("query", ("meta" -> Single("siteinfo")) +: params.toParams)) { response =>
      title.SiteInfo.fromJson(response.body("query").obj)
    }

  def apply(): ApiCall[title.SiteInfo] = apply(
    SiteInfoParams().param("siprop", Multi(DefaultProps))
  )
