package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.GeneratorModule
import ua.org.wikimedia.mediawiki4s.query.PropModule

import BindingSupport.FixedRows
import BindingSupport.propGenerator
import BindingSupport.sized

/** The parameters of `prop=links`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Links
  */
export generated.LinksParams

/** Response tier: fixed ([[PageLink]]).
  *
  * The pages a page links to. `limit` defaults to `max`.
  */
object Links:

  def apply(): PropModule["links", Vector[PageLink]] = apply(LinksParams())

  /** `pllimit=max` unless `params` set a limit. */
  def apply(params: LinksParams): PropModule["links", Vector[PageLink]] =
    FixedRows("links", "links", LinksParams.meta, () => sized(LinksParams.meta, params.toParams))

  /** The pages linked to by the queried pages, as a generator of a query. */
  def generator(): GeneratorModule = generator(LinksParams())

  /** `gpllimit=max` unless `params` set a limit. */
  def generator(params: LinksParams): GeneratorModule =
    propGenerator(LinksParams.meta, params.toParams)
