package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.ModuleError
import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.api.ApiResponse

/** The target wiki does not have this module: the extension is absent. */
final case class ModuleUnavailable(path: String)
    extends ModuleError(s"the wiki does not have the module $path")

object ModuleUnavailable:

  /** For the `mapError` of an action binding: an unknown action (`badvalue` of the `main` module)
    * becomes `ModuleUnavailable`, with the original as its cause; anything else, a `badvalue` of
    * the module itself included, is returned unchanged.
    */
  def fromError(meta: ModuleMeta)(error: WikiError): WikiError = error match
    case e: ApiError if e.code == "badvalue" && e.module.contains("main") =>
      val unavailable = ModuleUnavailable(meta.path)
      unavailable.initCause(e)
      unavailable
    case other => other

  /** For the decoder of a `meta=` or `list=` binding: throws [[ModuleUnavailable]] when the wiki
    * did not recognise the module.
    */
  def check(meta: ModuleMeta, response: ApiResponse): Unit =
    if unrecognized(response).contains(meta.name) then throw ModuleUnavailable(meta.path)

  /** The values the wiki did not recognise: those of every `unrecognizedvalues` warning of the
    * `query` module. The warning's text is localised and never parsed.
    */
  private[mediawiki4s] def unrecognized(response: ApiResponse): Set[String] =
    response.warnings
      .filter(w => w.code == "unrecognizedvalues" && w.module.contains("query"))
      .flatMap(_.data.objOpt.flatMap(_.get("values")).flatMap(_.arrOpt).toList.flatten)
      .flatMap(_.strOpt)
      .toSet
