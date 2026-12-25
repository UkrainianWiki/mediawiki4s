package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.json.IdCodecs
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, PropModule}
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

  /** A row of `images`, `ns` and `title`, as the file's title: its `title` read by the codec of
    * [[IdCodecs]], named, since this reader is a `Reader[FileTitle]` too.
    */
  private val row: Reader[FileTitle] =
    reader[ujson.Obj].map(row =>
      upickle.default.read[FileTitle](row("title"))(using IdCodecs.given_ReadWriter_FileTitle)
    )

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
