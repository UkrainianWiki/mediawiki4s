package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, GeneratorModule, PropModule}
import ua.org.wikimedia.mediawiki4s.title.FileTitle
import upickle.default.{Reader, reader}

import BindingSupport.{FixedRows, propGenerator, sized}

/** The parameters of `prop=images`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Images
  */
export generated.ImagesParams

/** Response tier: fixed (a [[FileTitle]] per file).
  *
  * The files a page uses, each read in the canonical form `File:`, whatever prefix the wiki writes
  * (the module lists only files, `ApiQueryImages`). `limit` defaults to `max`.
  */
object Images:

  private[mediawiki4s] val TitleKey: DeclaredKey[FileTitle] = DeclaredKey[FileTitle]("title")

  /** A row of `images`, `ns` and `title`, as the file's title. */
  private val row: Reader[FileTitle] = reader[ujson.Obj].map(TitleKey.required)

  def apply(): PropModule["images", Vector[FileTitle], Vector[FileTitle]] = apply(ImagesParams())

  /** `imlimit=max` unless `params` set a limit. */
  def apply(params: ImagesParams): PropModule["images", Vector[FileTitle], Vector[FileTitle]] =
    FixedRows["images", FileTitle](
      "images",
      "images",
      ImagesParams.meta,
      () => sized(ImagesParams.meta, params.toParams)
    )(using row)

  /** The files the queried pages use, as a generator of a query. */
  def generator(): GeneratorModule = generator(ImagesParams())

  /** `gimlimit=max` unless `params` set a limit. */
  def generator(params: ImagesParams): GeneratorModule =
    propGenerator(ImagesParams.meta, params.toParams)
