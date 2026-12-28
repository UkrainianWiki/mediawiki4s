package ua.org.wikimedia.mediawiki4s.record

import ua.org.wikimedia.mediawiki4s.title.FileName

/** What must be known of a file to show its picture in a page.
  *
  * @param name
  *   the name under which the file lies: for one asked for by a redirect, the name that it leads to
  * @param repository
  *   where it lies, by its name in `title.FileRules.repositories`: `local`, or `shared` for a file
  *   of Commons on another wiki of Wikimedia
  * @param languages
  *   the languages that a drawing has texts in, when it has several
  */
final case class FileFacts(
    name: FileName,
    repository: String,
    width: Int,
    height: Int,
    kind: FileKind,
    languages: Set[String]
):

  /** Whether the drawing has texts in `language`: `sr` is there when `sr-Latn` is
    * (`SvgHandler::getMatchedLanguage`).
    */
  def hasTextsIn(language: String): Boolean =
    languages.exists: own =>
      own.equalsIgnoreCase(language) ||
        own.regionMatches(true, 0, s"$language-", 0, language.length + 1)

/** The kinds of files that a page shows as pictures. */
enum FileKind:
  case Svg, Png, Jpeg, Gif, WebP

  /** Sound, video, books and every other kind, which is not shown. */
  case Other

object FileKind:

  /** The kind of a file by its MIME type (`image/jpeg`). */
  def ofMime(mime: String): FileKind = mime match
    case "image/svg+xml" => Svg
    case "image/png"     => Png
    case "image/jpeg"    => Jpeg
    case "image/gif"     => Gif
    case "image/webp"    => WebP
    case _               => Other
