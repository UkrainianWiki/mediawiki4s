package ua.org.wikimedia.mediawiki4s.modules

import java.util.Locale

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.{UploadResult, UploadWarning}
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.FileName

/** The parameters of `action=upload`, generated from the snapshot, in the order they were set. The
  * token is the session's; the binding sends the file or chunk as a file part of the request, not
  * as a parameter. https://www.mediawiki.org/wiki/API:Upload
  */
export generated.UploadParams

/** How `wiki.pages.upload` sends a file: its content type (`None`: by the file name's extension,
  * [[Upload.contentType]]), whether the wiki's warnings are ignored, and the size above which the
  * file goes in chunks of that size through the stash. A chunk size below [[Upload.MinChunkSize]]
  * is refused with `IllegalArgumentException`.
  */
final case class UploadOptions(
    contentType: Option[String] = None,
    ignoreWarnings: Boolean = false,
    chunkSize: Int = Upload.ChunkSize
):
  require(
    chunkSize >= Upload.MinChunkSize,
    s"chunkSize must be at least ${Upload.MinChunkSize} bytes, not $chunkSize"
  )

/** Response tier: fixed (`model.UploadResult`).
  *
  * Every request is a write with a csrf token: a whole file ([[file]]), one chunk of a file going
  * to the stash ([[chunk]]), or the publication of a stashed file ([[publish]]). Warnings are
  * values, never failures. Inside `F`, before anything is sent, each refuses params without a
  * `filename`, params that carry a file part of their own (`UploadParams.file`, `chunk`) and params
  * that set `async` or `checkstatus`; [[file]] and [[publish]] also refuse `stash`, which [[chunk]]
  * needs.
  */
object Upload:

  private[mediawiki4s] val FileNameKey: DeclaredKey[FileName] = DeclaredKey[FileName]("filename")

  /** The default chunk size, and the size above which `wiki.pages.upload` sends a file in chunks.
    */
  val ChunkSize: Int = 1048576

  /** MediaWiki's default minimum size of a chunk that is not the last. */
  val MinChunkSize: Int = 1024

  /** The content type of each file extension the library knows, in lower case. */
  val ContentTypes: Map[String, String] = Map(
    "png" -> "image/png",
    "jpg" -> "image/jpeg",
    "jpeg" -> "image/jpeg",
    "gif" -> "image/gif",
    "webp" -> "image/webp",
    "svg" -> "image/svg+xml",
    "tif" -> "image/tiff",
    "tiff" -> "image/tiff",
    "pdf" -> "application/pdf",
    "djvu" -> "image/vnd.djvu",
    "ogg" -> "application/ogg",
    "oga" -> "audio/ogg",
    "opus" -> "audio/ogg",
    "ogv" -> "video/ogg",
    "webm" -> "video/webm",
    "mp3" -> "audio/mpeg",
    "wav" -> "audio/wav",
    "flac" -> "audio/flac"
  )

  /** The content type of the text after the last `.` of `fileName`, in any case;
    * `application/octet-stream` for anything else.
    */
  def contentType(fileName: String): String =
    val at = fileName.lastIndexOf('.')
    val extension = if at >= 0 then fileName.substring(at + 1).toLowerCase(Locale.ROOT) else ""
    ContentTypes.getOrElse(extension, "application/octet-stream")

  /** What the wiki answered to one chunk. */
  enum ChunkResult:

    /** The chunk was stashed; the next one starts at `offset` and names `fileKey`. */
    case Continue(offset: Long, fileKey: String)

    /** The last chunk was stashed and the file assembled under `fileKey`. */
    case Stashed(fileKey: String)

    /** The wiki raised warnings. What the request stashed is only a fragment, so no file key. */
    case Warnings(warnings: List[UploadWarning])

    /** `config.dryRun`: what would have been sent, with the token unresolved. */
    case DryRun(request: ApiRequest)

  /** Uploads `bytes` in one request, as the file part `file` of type `contentType`, named after the
    * params' `filename`.
    */
  def file(params: UploadParams, bytes: Array[Byte], contentType: String): ApiCall[UploadResult] =
    published(
      params,
      PartNamed,
      () => Vector(FilePart("file", partName(params), contentType, bytes))
    )

  /** Sends one chunk, the file part `chunk`; `params` carry `stash`, `filesize`, `offset` and,
    * after the first chunk, the `filekey` of the previous answer.
    *
    * `wiki.pages.upload` sends a file in chunks for you; to drive a chunked upload by hand, send
    * the first chunk with `UploadParams().filename(name).stash().filesize(total).offset(0)` and
    * each next one with `offset(next).filekey(key)` from the [[ChunkResult.Continue]] of the chunk
    * before, its bytes starting at `next`; [[ChunkResult.Stashed]] names the key of the assembled
    * file, which `wiki.call(Upload.publish(UploadParams().filename(name).filekey(key)))` publishes
    * (without `stash`). A loop must also handle [[ChunkResult.Warnings]] (the wiki raised warnings
    * and the chunk is only a fragment, with no file key to go on with) and [[ChunkResult.DryRun]]
    * (under `config.dryRun` nothing was sent). Sent with `wiki.call`, each chunk is a paced write,
    * one `config.writeInterval` after the write before, where `wiki.pages.upload` paces only the
    * publication. A chunk whose answer is lost has an unknown outcome: do not send it again
    * blindly, as `wiki.pages.upload` does not.
    */
  def chunk(params: UploadParams, bytes: Array[Byte]): ApiCall[ChunkResult] =
    new ApiCall[ChunkResult]:
      def request: ApiRequest =
        write(
          params,
          () => Vector(FilePart("chunk", partName(params), "application/octet-stream", bytes))
        )

      def decode(response: ApiResponse): ChunkResult =
        if response.isDryRun then ChunkResult.DryRun(request)
        else
          val upload = answer(response)
          result(upload) match
            case "Continue" =>
              ChunkResult.Continue(required(upload, "offset", _.numOpt).toLong, fileKey(upload))
            case "Success" => ChunkResult.Stashed(fileKey(upload))
            case "Warning" => ChunkResult.Warnings(warnings(upload))
            case other     => unexpected(other)

  /** Publishes the stashed file that `params`' `filekey` names; no file part. */
  def publish(params: UploadParams): ApiCall[UploadResult] =
    published(params, "the wiki refuses an upload without one", () => Vector.empty)

  /** The requests of [[file]] and [[publish]]; params without a `filename` fail with `unnamed` as
    * the reason.
    */
  private def published(
      params: UploadParams,
      unnamed: String,
      files: () => Vector[FilePart]
  ): ApiCall[UploadResult] =
    new ApiCall[UploadResult]:
      def request: ApiRequest =
        filename(params, unnamed): Unit
        if params.contains(Stash) then
          throw IllegalArgumentException(
            s"$Stash is set: the wiki would only stash the file and answer without its name, so " +
              s"the outcome could not be read; upload without $Stash, or in chunks with " +
              "wiki.pages.upload"
          )
        write(params, files)

      def decode(response: ApiResponse): UploadResult =
        if response.isDryRun then UploadResult.DryRun(request)
        else
          val upload = answer(response)
          result(upload) match
            case "Success" =>
              val info = upload.obj.get("imageinfo").flatMap(_.objOpt)
              def address(key: String) = info.flatMap(_.get(key)).flatMap(_.strOpt)
              UploadResult.Uploaded(
                fileName(upload),
                address("url"),
                address("descriptionurl"),
                address("sha1"),
                warnings(upload)
              )
            case "Warning" =>
              UploadResult.Warnings(
                warnings(upload),
                upload.obj.get("filekey").flatMap(_.strOpt)
              )
            case other => unexpected(other)

  /** Parameters the binding refuses: it cannot read the queued answer they ask for. */
  private val Queued: Seq[String] = Seq("async", "checkstatus")

  /** Stashes the file only: the params of [[chunk]] carry it; [[file]] and [[publish]] refuse it,
    * because the answer would name no file.
    */
  private val Stash = "stash"

  /** The request of `params` with exactly `files` as its file parts; read inside `F`, where it
    * fails with `IllegalArgumentException`, sending nothing, for params that carry a file part of
    * their own (`UploadParams.file`, `chunk`: the binding sends its own) or set `async` or
    * `checkstatus` (the outcome of a queued upload would be unknown).
    */
  private def write(params: UploadParams, files: () => Vector[FilePart]): ApiRequest =
    val carried = params.toFiles.map(_.name)
    if carried.nonEmpty then
      val verb = if carried.size == 1 then "is" else "are"
      throw IllegalArgumentException(
        s"${carried.mkString(" and ")} $verb set: Upload sends the file part itself; build the " +
          "params without file(...) and chunk(...)"
      )
    Queued.find(params.contains).foreach { name =>
      throw IllegalArgumentException(
        s"$name is set: Upload cannot read a queued upload's answer, so the outcome would be " +
          s"unknown; upload without $name"
      )
    }
    params.toRequest.copy(files = files())

  private val PartNamed = "the file part is named after it"

  /** The target file name, which also names the file part. */
  private def partName(params: UploadParams): String = filename(params, PartNamed)

  /** The target file name; `IllegalArgumentException` giving `reason` when the params set none. */
  private def filename(params: UploadParams, reason: String): String =
    params.get("filename").collect { case Single(name) => name }.getOrElse {
      throw IllegalArgumentException(
        s"filename is not set: $reason; set UploadParams().filename(...)"
      )
    }

  private def answer(response: ApiResponse): ujson.Value =
    response.body.objOpt
      .flatMap(_.get("upload"))
      .filter(_.objOpt.isDefined)
      .getOrElse(malformed("the answer has no upload object"))

  private def result(upload: ujson.Value): String = required(upload, "result", _.strOpt)

  private def fileKey(upload: ujson.Value): String = required(upload, "filekey", _.strOpt)

  private def fileName(upload: ujson.Value): FileName =
    Try(FileNameKey.required(ujson.Obj(upload.obj)))
      .getOrElse(malformed(s"the answer has no valid ${FileNameKey.key}"))

  private def required[A](upload: ujson.Value, key: String, read: ujson.Value => Option[A]): A =
    upload.obj.get(key).flatMap(read).getOrElse(malformed(s"the answer has no valid $key"))

  private def unexpected(result: String): Nothing =
    malformed(s"action=upload answered result=$result")

  private def malformed(detail: String): Nothing =
    throw DecodeError(detail, new IllegalStateException(detail))

  /** The answer's warnings in their order. A listed code with a value of another shape, and every
    * other code, is `Other` with the value as JSON text.
    */
  private def warnings(upload: ujson.Value): List[UploadWarning] =
    upload.obj.get("warnings") match
      case Some(ujson.Obj(items))                  => items.iterator.map(warning).toList
      case Some(ujson.Arr(items)) if items.isEmpty => Nil
      case Some(other) => List(UploadWarning.Other("warnings", ujson.write(other)))
      case None        => Nil

  // A warning's value is a name, an array of names or anything else, which is kept as `Other`, and
  // its key is the code matched here: no key of one kind, so none is declared.
  // scalafix:off NoHandReadId
  private def warning(code: String, value: ujson.Value): UploadWarning =
    (code, value) match
      case ("exists", ujson.Str(name))            => UploadWarning.Exists(FileName(name))
      case ("duplicate-archive", ujson.Str(name)) => UploadWarning.DuplicateArchive(FileName(name))
      case ("was-deleted", ujson.Str(name))       => UploadWarning.WasDeleted(FileName(name))
      case ("badfilename", ujson.Str(name))       => UploadWarning.BadFilename(FileName(name))
      case ("duplicate", ujson.Arr(names)) if names.forall(_.strOpt.isDefined) =>
        UploadWarning.Duplicate(names.map(n => FileName(n.str)).toList)
      case ("nochange", _) => UploadWarning.NoChange
      case _               => UploadWarning.Other(code, ujson.write(value))
  // scalafix:on NoHandReadId
