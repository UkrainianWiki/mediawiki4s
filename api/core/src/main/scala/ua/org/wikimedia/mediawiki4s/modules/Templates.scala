package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, GeneratorModule, PropModule}

import BindingSupport.{FixedRows, propGenerator, sized}

/** The parameters of `prop=templates`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Templates
  */
export generated.TemplatesParams

/** Response tier: fixed ([[PageLink]]).
  *
  * The templates a page transcludes. `limit` defaults to `max`.
  */
object Templates:

  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = PageLink.keys

  def apply(): PropModule["templates", Vector[PageLink], Vector[PageLink]] = apply(
    TemplatesParams()
  )

  /** `tllimit=max` unless `params` set a limit. */
  def apply(params: TemplatesParams): PropModule["templates", Vector[PageLink], Vector[PageLink]] =
    FixedRows(
      "templates",
      "templates",
      TemplatesParams.meta,
      () => sized(TemplatesParams.meta, params.toParams)
    )

  /** The templates the queried pages transclude, as a generator of a query. */
  def generator(): GeneratorModule = generator(TemplatesParams())

  /** `gtllimit=max` unless `params` set a limit. */
  def generator(params: TemplatesParams): GeneratorModule =
    propGenerator(TemplatesParams.meta, params.toParams)
