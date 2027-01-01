package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, GeneratorModule, PropModule}

import BindingSupport.{FixedRows, propGenerator, sized}

/** The parameters of `prop=links`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Links
  */
export generated.LinksParams

/** Response tier: fixed ([[PageLink]]).
  *
  * The pages a page links to. `limit` defaults to `max`.
  */
object Links:

  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = PageLink.keys

  def apply(): PropModule["links", Vector[PageLink], Vector[PageLink]] = apply(LinksParams())

  /** `pllimit=max` unless `params` set a limit. */
  def apply(params: LinksParams): PropModule["links", Vector[PageLink], Vector[PageLink]] =
    FixedRows("links", "links", LinksParams.meta, () => sized(LinksParams.meta, params.toParams))

  /** The pages linked to by the queried pages, as a generator of a query. */
  def generator(): GeneratorModule = generator(LinksParams())

  /** `gpllimit=max` unless `params` set a limit. */
  def generator(params: LinksParams): GeneratorModule =
    propGenerator(LinksParams.meta, params.toParams)
