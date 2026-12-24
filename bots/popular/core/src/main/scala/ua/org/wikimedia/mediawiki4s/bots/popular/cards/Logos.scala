package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import scala.util.Try

import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.modules.{ImageInfo, ImageInfoParams}
import ua.org.wikimedia.mediawiki4s.query.PageResult

/** The cards' logos, from Commons as PNG thumbnails. */
object Logos:
  private val FilePrefix = "File:"

  /** Each file's thumbnail `width` pixels wide, by file name; a file Commons lacks, or whose
    * thumbnail cannot be fetched, is left out.
    */
  def load(
      commons: Wiki[Identity],
      files: Vector[String],
      width: Int,
      fetch: Fetch
  ): Map[String, Logo] =
    commons.query
      .titles(files.map(FilePrefix + _))
      .prop(ImageInfo(ImageInfo.thumb, ImageInfoParams().urlwidth(width.toLong)))
      .pages
      .all
      .collect { case PageResult.Found(_, _, title, props, _) =>
        props.imageinfo.headOption.flatMap { info =>
          for
            address <- info.thumburl
            w <- info.thumbwidth
            h <- info.thumbheight
            uri <- Uri.parse(address).toOption
            png <- fetched(fetch, uri)
          yield title.value.stripPrefix(FilePrefix) -> Logo(png, w, h)
        }
      }
      .flatten
      .toMap

  private def fetched(fetch: Fetch, uri: Uri): Option[Array[Byte]] =
    // An interrupt is not caught: `Try` holds only what `NonFatal` does.
    Try(fetch.bytes(uri)).toOption
