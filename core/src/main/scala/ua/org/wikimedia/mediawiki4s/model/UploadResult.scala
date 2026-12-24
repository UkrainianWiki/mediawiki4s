package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.title.FileName

/** One warning of `action=upload`: a reason the wiki did not publish the file without being told to
  * ignore warnings.
  */
enum UploadWarning:

  /** A file of this name exists. */
  case Exists(fileName: FileName)

  /** Files with the same content exist under these names. */
  case Duplicate(fileNames: List[FileName])

  /** A deleted file had the same content. */
  case DuplicateArchive(fileName: FileName)

  /** A file of this name was deleted. */
  case WasDeleted(fileName: FileName)

  /** The name is not valid as given; the wiki would use `normalized`. */
  case BadFilename(normalized: FileName)

  /** The content is that of the file's current version. */
  case NoChange

  /** Any other warning, or a known one in another shape: its code and its value as JSON text. */
  case Other(code: String, detail: String)

/** What `action=upload` answered. */
enum UploadResult:

  /** The file was published. `warnings` are those the wiki raised and that were ignored on request.
    */
  case Uploaded(
      fileName: FileName,
      url: Option[String],
      descriptionUrl: Option[String],
      sha1: Option[String],
      warnings: List[UploadWarning]
  )

  /** Nothing was published. `fileKey` names the whole file in the stash when the wiki stashed it;
    * `None` for a chunked upload stopped by a chunk's warnings, whose stash holds only a fragment.
    */
  case Warnings(warnings: List[UploadWarning], fileKey: Option[String])

  /** `config.dryRun`: what would have been sent first, with the token unresolved. */
  case DryRun(request: ApiRequest)
