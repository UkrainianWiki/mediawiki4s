package ua.org.wikimedia.mediawiki4s.wikimedia

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.query.Fields.optional
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, PropModule, RowOf}
import ua.org.wikimedia.mediawiki4s.title.FileName
import ua.org.wikimedia.mediawiki4s.wikimedia.model.ImageSource

import BindingSupport.*

/** The parameters of `prop=pageimages` (PageImages), generated from the Wikimedia snapshot.
  * https://www.mediawiki.org/wiki/Extension:PageImages
  *
  * `piprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for (`BindingSupport.propParameter`).
  */
export generated.PageImagesParams

/** Response tier: selected.
  *
  * The image that represents a page, read from the page object itself, so a page's row is
  * `(pageimages: row)`, read from the page's answers joined. For a file page the image is the file.
  * `limit` defaults to `max` (50, or 100 with `apihighlimits`); the query engine follows the
  * continuation for the pages beyond it.
  *
  * Every field is an `Option`: PageImages' `ApiQueryPageImages::execute` (master) sends nothing for
  * a page without a page image, and `setResultValues` sends `thumbnail` and `original` only when
  * the file is found (`thumbnail` also only when a thumbnail with an address could be made). An
  * image whose `source` the server sends as null (`UrlUtils::expand` failed) reads as `None` too.
  * {{{
  * wiki.query
  *   .titles(Seq(PageTitle("Example")))
  *   .prop(PageImages(PageImages.name ++ PageImages.original))
  *   .pages
  * }}}
  */
object PageImages:

  /** `piprop=name`: the image's file name, without the namespace (the key `pageimage`, an
    * underscore read as a space); `None` for a page without a page image.
    */
  val name: Fields["pageimage" *: EmptyTuple, Option[FileName] *: EmptyTuple] =
    optional[FileName]("pageimage", Gate.anyOf("name"), "pageimage")

  /** `piprop=thumbnail`: a thumbnail `PageImagesParams.thumbsize` pixels wide (50 by default);
    * `None` for a page without an image, a file that is not found, one no thumbnail can be made of,
    * or a thumbnail sent without an address.
    */
  val thumbnail: Fields["thumbnail" *: EmptyTuple, Option[ImageSource] *: EmptyTuple] =
    optionalBy("thumbnail", Gate.anyOf("thumbnail"), "thumbnail")(image)

  /** `piprop=original`: the file itself; `None` for a page without an image, a file that is not
    * found, or one sent without an address.
    */
  val original: Fields["original" *: EmptyTuple, Option[ImageSource] *: EmptyTuple] =
    optionalBy("original", Gate.anyOf("original"), "original")(image)

  /** What the server sends without `piprop` (its default is `thumbnail|name`); sent explicitly. */
  val default: Fields[
    "thumbnail" *: "pageimage" *: EmptyTuple,
    Option[ImageSource] *: Option[FileName] *: EmptyTuple
  ] = thumbnail ++ name

  def apply(): PropModule["pageimages", default.Row, default.Row] =
    Prop(default, PageImagesParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): PropModule["pageimages", RowOf[N, V], RowOf[N, V]] =
    Prop(fields, PageImagesParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: PageImagesParams
  ): PropModule["pageimages", RowOf[N, V], RowOf[N, V]] = Prop(fields, params)

  /** The image under its key: `None` for one whose `source` is null (no address); a size of 0 is
    * `None` ([[ImageSource]]).
    */
  private def image(value: ujson.Value): Option[ImageSource] =
    val obj = objectOf(value, "image")
    Option.when(obj.value.get("source").exists(_ != ujson.Null)) {
      def size(key: String) = requiredKey[Int](obj, "image", key)
      ImageSource(
        requiredKey[String](obj, "image", "source"),
        Option.when(size("width") != 0)(size("width")),
        Option.when(size("height") != 0)(size("height"))
      )
    }

  /** `pilimit=max` unless `params` set a limit; `piprop` from the selection. */
  private final class Prop[N <: Tuple, V <: Tuple](fields: Fields[N, V], options: PageImagesParams)
      extends PropModule["pageimages", RowOf[N, V], RowOf[N, V]]:
    def name: "pageimages" = "pageimages"

    def params: Vector[(String, ParamValue)] =
      val meta = PageImagesParams.meta
      propForm(meta, propParameter(meta, fields, sized(meta, options.toParams)))

    def decode(page: ujson.Obj): RowOf[N, V] = fields.decode(page)

    /** Every field is an `Option` already: on a found page `None` means the page has no such image;
      * in a slice it can also mean that this answer does not carry it.
      */
    def decodeSlice(page: ujson.Obj): RowOf[N, V] = decode(page)
