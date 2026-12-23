package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, PropModule}

import BindingSupport.{FixedRows, propGenerator, sized}

/** The parameters of `prop=images`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Images
  */
export generated.ImagesParams

/** Response tier: fixed ([[PageLink]]).
  *
  * The files a page uses. `limit` defaults to `max`.
  */
object Images:

  def apply(): PropModule["images", Vector[PageLink], Vector[PageLink]] = apply(ImagesParams())

  /** `imlimit=max` unless `params` set a limit. */
  def apply(params: ImagesParams): PropModule["images", Vector[PageLink], Vector[PageLink]] =
    FixedRows(
      "images",
      "images",
      ImagesParams.meta,
      () => sized(ImagesParams.meta, params.toParams)
    )

  /** The files the queried pages use, as a generator of a query. */
  def generator(): GeneratorModule = generator(ImagesParams())

  /** `gimlimit=max` unless `params` set a limit. */
  def generator(params: ImagesParams): GeneratorModule =
    propGenerator(ImagesParams.meta, params.toParams)
