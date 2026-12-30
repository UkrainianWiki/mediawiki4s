package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.model
import upickle.default.reader

/** The parameters of `action=paraminfo`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Paraminfo
  */
export generated.ParamInfoParams

/** Response tier: fixed (`model.ParamInfo`). */
object ParamInfo:
  private val decoder = reader[model.ParamInfo]

  def apply(params: ParamInfoParams): ApiCall[model.ParamInfo] =
    ApiCall(params.toRequest)(response => response.body.transform(decoder))

  def apply(modules: String*): ApiCall[model.ParamInfo] =
    apply(ParamInfoParams().modules(modules*).helpformat(ParamInfoParams.Helpformat.None))
