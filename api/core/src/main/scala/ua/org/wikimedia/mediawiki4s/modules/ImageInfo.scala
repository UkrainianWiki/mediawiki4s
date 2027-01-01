package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.imageinfo.{ExtMetadataValue, MetadataItem}
import ua.org.wikimedia.mediawiki4s.query.Fields.{computed, flag, optional, optionalId}
import ua.org.wikimedia.mediawiki4s.query.{FieldReader, Fields, Gate, PropModule, RowOf}
import ua.org.wikimedia.mediawiki4s.record.*
import ua.org.wikimedia.mediawiki4s.title.{FileForm, FileTitle, Title}
import ua.org.wikimedia.mediawiki4s.user.UserTarget

import BindingSupport.{SelectedRows, actorByFlags, optionalText, propParameter, sized}

/** The parameters of `prop=imageinfo`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Imageinfo
  *
  * `iiprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.ImageInfoParams

/** Response tier: selected.
  *
  * A row holds exactly the fields that were selected, combined with `++`:
  * {{{
  * val file = ImageInfo.url ++ ImageInfo.user ++ ImageInfo.timestamp
  * wiki.query.titles(Seq(File("Example.jpg"))).prop(ImageInfo(file)).pages
  * }}}
  * A page's row is `(imageinfo: Vector[row])`, the latest version first, empty for a page without
  * `imageinfo`. It holds at most `iilimit` versions (the latest only when no limit is set),
  * whatever the page set; the full history of one file is [[ImageInfo.history]]:
  * {{{
  * wiki.pager(ImageInfo.history("File:Example.jpg", file)).all   // every version, latest first
  * }}}
  * There is no `default` selection, so no `apply()` without fields.
  */
object ImageInfo:

  // The fields; a label is the response key. `size` is labelled `bytes` (a reserved name) and
  // reads the key `size`. Every field is optional: the server omits what it does not know, and
  // `userid` is 0 for an anonymous uploader, which reads as None; `unregistered` tells it apart.

  val timestamp: Fields["timestamp" *: EmptyTuple, Option[Instant] *: EmptyTuple] =
    optional[Instant]("timestamp")

  /** The uploader, read from the flags `ApiQueryImageInfo::getInfo` sets (`anon` for no account,
    * `temp` for a temporary one; [[BindingSupport.actorByFlags]]); `None` when it is hidden from
    * this reader.
    */
  val user: Fields["user" *: EmptyTuple, Option[UserTarget.Actor] *: EmptyTuple] =
    actorByFlags("user", Gate.anyOf("user"))

  val userid: Fields["userid" *: EmptyTuple, Option[UserId] *: EmptyTuple] =
    optionalId[UserId]("userid")

  /** true when the server reports user id 0: an IP address or a name without a local account. */
  val unregistered: Fields["unregistered" *: EmptyTuple, Boolean *: EmptyTuple] =
    computed("unregistered", Gate.anyOf("userid"))(Revisions.reportsUserIdZero)

  val comment: Fields["comment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("comment")

  val parsedcomment: Fields["parsedcomment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("parsedcomment")

  val canonicaltitle: Fields["canonicaltitle" *: EmptyTuple, Option[FileTitle] *: EmptyTuple] =
    optional[FileTitle]("canonicaltitle")

  /** The file's address and the addresses of its description page. */
  val url: Fields[
    "url" *: "descriptionurl" *: "descriptionshorturl" *: EmptyTuple,
    Option[String] *: Option[String] *: Option[String] *: EmptyTuple
  ] =
    optional[String]("url") ++ optional[String]("descriptionurl", Gate.anyOf("url")) ++
      optional[String]("descriptionshorturl", Gate.anyOf("url"))

  /** The thumbnail's address, size and HTML attributes. The server fills them only when `urlwidth`
    * or `urlheight` was asked for, otherwise they are `None`. Not part of [[all]]. A thumbnail the
    * server could not make reads as `None` (its `thumberror` is not read).
    *
    * `thumbattribs` (since MediaWiki 1.47) are the attributes of the thumbnail's `img` element as
    * `ApiQueryImageInfo::getInfo` writes them from `MediaTransformOutput::getAttribs`, beside
    * `thumburl`: `src`, `decoding`, `width` and `height` (numbers), `srcset` and the others
    * `ThumbnailImage::getAttribs` sets, or what a media handler's own output gives. `None` before
    * 1.47 and whenever `thumburl` is; an output without attributes (the base
    * `MediaTransformOutput::getAttribs`, PHP's empty array written as `[]`) reads as an empty
    * object.
    */
  val thumb: Fields[
    "thumburl" *: "thumbwidth" *: "thumbheight" *: "thumbattribs" *: EmptyTuple,
    Option[String] *: Option[Int] *: Option[Int] *: Option[ujson.Obj] *: EmptyTuple
  ] =
    optional[String]("thumburl", Gate.anyOf("url")) ++
      optional[Int]("thumbwidth", Gate.anyOf("url")) ++
      optional[Int]("thumbheight", Gate.anyOf("url")) ++
      optional[ujson.Obj]("thumbattribs", Gate.anyOf("url"))(using thumbAttributes)

  private def thumbAttributes: FieldReader[ujson.Obj] = value =>
    BindingSupport.answerObjectOf(value, "thumbattribs")

  /** The size in bytes, the width and the height. */
  val size: Fields[
    "bytes" *: "width" *: "height" *: EmptyTuple,
    Option[Long] *: Option[Int] *: Option[Int] *: EmptyTuple
  ] =
    optional[Long]("bytes", Gate.anyOf("size"), "size") ++
      optional[Int]("width", Gate.anyOf("size")) ++ optional[Int]("height", Gate.anyOf("size"))

  /** How many pages a file of pages has (PDF, DjVu, TIFF). `ApiQueryImageInfo::getInfo` leaves it
    * out for any other file. Not part of [[all]].
    */
  val pagecount: Fields["pagecount" *: EmptyTuple, Option[Int] *: EmptyTuple] =
    optional[Int]("pagecount", Gate.anyOf("size"))

  /** How many seconds a sound, a video or an animated GIF plays. `ApiQueryImageInfo::getInfo`
    * leaves it out when it is 0, as for a picture that does not move. Not part of [[all]].
    */
  val duration: Fields["duration" *: EmptyTuple, Option[Double] *: EmptyTuple] =
    optional[Double]("duration", Gate.anyOf("size"))

  val sha1: Fields["sha1" *: EmptyTuple, Option[String] *: EmptyTuple] = optional[String]("sha1")

  val mime: Fields["mime" *: EmptyTuple, Option[String] *: EmptyTuple] = optional[String]("mime")

  val thumbmime: Fields["thumbmime" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("thumbmime")

  val mediatype: Fields["mediatype" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("mediatype")

  val metadata: Fields["metadata" *: EmptyTuple, Option[Vector[MetadataItem]] *: EmptyTuple] =
    optional[Vector[MetadataItem]]("metadata")

  val commonmetadata
      : Fields["commonmetadata" *: EmptyTuple, Option[Vector[MetadataItem]] *: EmptyTuple] =
    optional[Vector[MetadataItem]]("commonmetadata")

  /** A file's extended metadata, by name. Older versions write an empty one as `[]`, PHP's empty
    * array not marked as a map (the version scan saw it on MediaWiki 1.31 and 1.35, not from 1.39
    * on), which is read as an empty map, as [[BindingSupport.answerObjectOf]] reads it.
    */
  val extmetadata
      : Fields["extmetadata" *: EmptyTuple, Option[Map[String, ExtMetadataValue]] *: EmptyTuple] =
    optional[Map[String, ExtMetadataValue]]("extmetadata")(using extmetadataEntries)

  private def extmetadataEntries: FieldReader[Map[String, ExtMetadataValue]] = value =>
    upickle.default.read[Map[String, ExtMetadataValue]](
      BindingSupport.answerObjectOf(value, "extmetadata"),
      trace = false
    )

  val archivename: Fields["archivename" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("archivename")

  val bitdepth: Fields["bitdepth" *: EmptyTuple, Option[Int] *: EmptyTuple] =
    optional[Int]("bitdepth")

  /** `iiprop=uploadwarning`: the HTML of the warning an upload under this file's name would give,
    * `None` when it would give none. The server sends it under the key `html`, always when the prop
    * is asked for and `""` for no warning (`ApiQueryImageInfo::getInfo`:
    * `$vals['html'] = SpecialUpload::getExistsWarning(...)`), so the label is the prop's name and
    * `""` reads as `None`.
    */
  val uploadwarning: Fields["uploadwarning" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optionalText("uploadwarning", Gate.anyOf("uploadwarning"), "html")

  /** The uploader is hidden (revision deletion, suppressed or not): `user` and `userid` are then
    * `None` to a reader who may not see it.
    */
  val userhidden: Fields["userhidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("userhidden", Gate.anyOf("user", "userid"))

  /** The comment is hidden (revision deletion, suppressed or not): `comment` and `parsedcomment`
    * are then `None` to a reader who may not see it.
    */
  val commenthidden: Fields["commenthidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("commenthidden", Gate.anyOf("comment", "parsedcomment"))

  /** The file's content is hidden (revision deletion, suppressed or not): `url`, `sha1` and the
    * other content fields are then `None`, to every reader. Not part of [[all]].
    */
  val filehidden: Fields["filehidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("filehidden", Gate.Always)

  /** The eighteen props, without the flags. */
  val all: Fields[
    (
        "timestamp",
        "user",
        "userid",
        "comment",
        "parsedcomment",
        "canonicaltitle",
        "url",
        "descriptionurl",
        "descriptionshorturl",
        "bytes",
        "width",
        "height",
        "sha1",
        "mime",
        "thumbmime",
        "mediatype",
        "metadata",
        "commonmetadata",
        "extmetadata",
        "archivename",
        "bitdepth",
        "uploadwarning"
    ),
    (
        Option[Instant],
        Option[UserTarget.Actor],
        Option[UserId],
        Option[String],
        Option[String],
        Option[FileTitle],
        Option[String],
        Option[String],
        Option[String],
        Option[Long],
        Option[Int],
        Option[Int],
        Option[String],
        Option[String],
        Option[String],
        Option[String],
        Option[Vector[MetadataItem]],
        Option[Vector[MetadataItem]],
        Option[Map[String, ExtMetadataValue]],
        Option[String],
        Option[Int],
        Option[String]
    )
  ] = timestamp ++ user ++ userid ++ comment ++ parsedcomment ++ canonicaltitle ++ url ++
    size ++ sha1 ++ mime ++ thumbmime ++ mediatype ++ metadata ++ commonmetadata ++ extmetadata ++
    archivename ++ bitdepth ++ uploadwarning

  /** What a [[FileVersionRecord]] needs; convert a row with [[toRecord]]. */
  val recordFields: Fields[
    "timestamp" *: "user" *: "userid" *: "unregistered" *: "userhidden" *: "comment" *:
      "commenthidden" *: "bytes" *: "width" *: "height" *: "sha1" *: "mime" *: "url" *:
      "descriptionurl" *: "descriptionshorturl" *: "archivename" *: "filehidden" *: EmptyTuple,
    Option[Instant] *: Option[UserTarget.Actor] *: Option[UserId] *: Boolean *: Boolean *:
      Option[String] *: Boolean *: Option[Long] *: Option[Int] *: Option[Int] *: Option[String] *:
      Option[String] *: Option[String] *: Option[String] *: Option[String] *: Option[String] *:
      Boolean *: EmptyTuple
  ] =
    timestamp ++ user ++ userid ++ unregistered ++ userhidden ++ comment ++
      commenthidden ++ size ++ sha1 ++ mime ++ url ++ archivename ++ filehidden

  /** The record of one version of `file`. */
  def toRecord(file: Title, row: recordFields.Row): FileVersionRecord =
    FileVersionRecord(
      file = file,
      timestamp = row.timestamp,
      contributor = Contributor.from(
        row.user,
        row.userid,
        unregistered = row.unregistered,
        hidden = row.userhidden
      ),
      comment = row.comment,
      bytes = row.bytes,
      width = row.width,
      height = row.height,
      sha1 = row.sha1.flatMap(Sha1.fromHex),
      mime = row.mime,
      url = row.url,
      archiveName = row.archivename,
      visibility = Visibility(
        contentHidden = row.filehidden,
        commentHidden = row.commenthidden,
        contributorHidden = row.userhidden
      )
    )

  /** The versions of each file in a query: a page's row is `(imageinfo: Vector[row])`. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): PropModule["imageinfo", Vector[RowOf[N, V]], Vector[RowOf[N, V]]] =
    apply(fields, ImageInfoParams())

  /** No `iilimit` is added: it counts the versions of each file, and without it the latest only. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: ImageInfoParams
  ): PropModule["imageinfo", Vector[RowOf[N, V]], Vector[RowOf[N, V]]] =
    new SelectedRows(
      "imageinfo",
      "imageinfo",
      ImageInfoParams.meta,
      fields,
      () => wire(fields, params.toParams)
    ):
      /** `iistart` continues one file's versions, and the server sets it only when the request
        * holds exactly one file; following it would make the result depend on how the page set is
        * chunked. `iicontinue`, between the files of a request, is followed.
        */
      override def declinedContinuation: Set[String] = Set("iistart")

  /** What a page needs of each file of a query (`record.FileFacts`), of the latest version: `None`
    * for a page that is no file here, nor in a repository that the wiki shares. A file asked for by
    * a redirect has the name of the one it leads to. The answer does not tell in which languages a
    * drawing has texts, so `languages` is empty.
    */
  def facts(): PropModule["imageinfo", Option[FileFacts], Option[FileFacts]] =
    new PropModule["imageinfo", Option[FileFacts], Option[FileFacts]]:
      private val rows = apply(FactsFields)
      def name: "imageinfo" = "imageinfo"
      def params: Vector[(String, ParamValue)] = rows.params
      override def declinedContinuation: Set[String] = rows.declinedContinuation
      def decode(page: ujson.Obj): Option[FileFacts] =
        rows.decode(page).headOption.map(factsOf(page, _))
      def decodeSlice(page: ujson.Obj): Option[FileFacts] = decode(page)

  private val FactsFields = canonicaltitle ++ size ++ pagecount ++ duration ++ mime

  private def factsOf(page: ujson.Obj, row: FactsFields.Row): FileFacts =
    def told[A](key: String, value: Option[A]): A =
      value.getOrElse(throw IllegalArgumentException(s"imageinfo: $key is missing"))
    FileFacts(
      name = told("canonicaltitle", row.canonicaltitle).name,
      repository = told("imagerepository", page.value.get("imagerepository")).str,
      width = told("width", row.width),
      height = told("height", row.height),
      mime = told("mime", row.mime),
      bytes = told("size", row.bytes),
      seconds = row.duration.getOrElse(0),
      pageCount = row.pagecount,
      languages = Set.empty
    )

  /** The versions of one file, given by its name or its title and sent as its title, latest first;
    * a missing file, or a page without `imageinfo`, gives no items.
    */
  def history[A, N <: Tuple, V <: Tuple](file: A, fields: Fields[N, V])(using
      FileForm[A]
  ): PagedCall[RowOf[N, V]] =
    history(file, fields, ImageInfoParams())

  /** Without a limit in `params`, `iilimit=max` is sent. */
  def history[A, N <: Tuple, V <: Tuple](
      file: A,
      fields: Fields[N, V],
      params: ImageInfoParams
  )(using form: FileForm[A]): PagedCall[RowOf[N, V]] =
    val target = "titles" -> Multi(Seq(form.title(file).value))
    PagedCall {
      val own = sized(ImageInfoParams.meta, params.toParams)
      ApiRequest("query", Vector("prop" -> Single("imageinfo"), target) ++ wire(fields, own))
    } { response =>
      // an absent "query" or "pages" means no pages
      response.body.obj
        .get("query")
        .flatMap(_.obj.get("pages"))
        .fold(Vector.empty)(_.arr.toVector.flatMap(page => fields.decodeArray(page, "imageinfo")))
    }

  /** `iiprop` from the fields; the other parameters are the params' own. A thumbnail width or
    * height (`ImageInfoParams.urlwidth`, `urlheight`, or either set through `param` in any value
    * form) that is not one whole number, or is below 1, fails with `IllegalArgumentException`
    * inside `F`, before anything is sent.
    */
  private def wire(
      fields: Fields[?, ?],
      params: Vector[(String, ParamValue)]
  ): Vector[(String, ParamValue)] =
    for case (name @ ("iiurlwidth" | "iiurlheight"), value) <- params do
      val pixels = value match
        case Single(text)               => text.toLongOption
        case Multi(Seq(text))           => text.toLongOption
        case Multi(_) | ParamValue.Flag => None
      pixels match
        case Some(n) if n >= 1 => ()
        case Some(n)           =>
          throw IllegalArgumentException(s"$name must be at least 1 pixel, not $n")
        case None =>
          throw IllegalArgumentException(
            s"$name must be one whole number of pixels, not ${shown(value)}"
          )
    propParameter(ImageInfoParams.meta, fields, params)

  /** A value as the wire would carry it. */
  private def shown(value: ParamValue): String = value match
    case Single(text)    => text
    case Multi(texts)    => texts.mkString("|")
    case ParamValue.Flag => "a flag"
