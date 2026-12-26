package ua.org.wikimedia.mediawiki4s.dumps.history

import ua.org.wikimedia.mediawiki4s.dumps.{DumpSource, Http}

/** Wikimedia's edit history files of `source`: the site's
  * (https://dumps.wikimedia.org/other/mediawiki_history/, described at
  * https://dumps.wikimedia.org/other/mediawiki_history/readme.html) or those in a folder of the
  * same layout. They have every edit of a wiki without its text. The whole set is made anew each
  * month and the site keeps the newest versions only.
  *
  * Of a [[DumpSource.Site]] the files a wiki has are read from the site's listing, and a file is
  * downloaded once into the folder that the source keeps files in; one can be over a gigabyte, and
  * [[PartFile.size]] tells before. A site that keeps nothing is an `IllegalArgumentException`,
  * since a file is always downloaded whole. One `HistoryFiles` asks the site one thing at a time,
  * also when several threads use it: a call waits for the one before it, a download included. A
  * refusal is [[DumpError.Http]]; a connection that never opens stays sttp's `SttpClientException`,
  * after the attempts of `http`.
  *
  * Of a [[DumpSource.Folder]] nothing is asked of the network (`http` is not used) and nothing is
  * written: the files are listed by their names and read where they lie. The site gives no checksum
  * of them, so `verify` changes nothing. What may not be read fails as the `IOException` that names
  * it. A folder that is itself not there, or has no `other/mediawiki_history`, is
  * [[DumpError.NoFile]], naming what is missing, in everything asked of it. A version that is still
  * being copied into the folder may lack files, or have one cut short, and nothing there tells.
  */
final class HistoryFiles(http: Http, private[mediawiki4s] val source: DumpSource):

  /** The folder of the files, read without the site: the one that the site's files are downloaded
    * into, or the source's own. Asked directly, a folder that is not there is simply empty, while
    * [[versions]], [[parts]] and [[file]] here tell it as [[DumpError.NoFile]] for a
    * [[DumpSource.Folder]].
    */
  val kept: HistoryStore = source match
    case DumpSource.Site(_, Some(folder)) => HistoryStore(folder)
    case DumpSource.Site(_, None)         =>
      throw IllegalArgumentException(
        "the edit history files are downloaded whole, so their source needs a folder to keep them in"
      )
    case DumpSource.Folder(root, _) => HistoryStore(root)

  private val sourceParts: SourceParts = source match
    case DumpSource.Site(root, _)   => SiteParts(http, root, kept)
    case DumpSource.Folder(root, _) => FolderParts(root, kept)

  /** The versions there are, the newest first. At the site they are those of its listing:
    * [[DumpError.NoFile]] when it has none, and no versions for one in a form the library does not
    * know. In a folder they are those with a file of any wiki.
    */
  def versions: Vector[HistoryVersion] = sourceParts.versions

  /** The files of `wiki` (`{language}.{project}`) in `version`, in the order of time: one for all
    * years, one a year or one a month, as the site splits it. None for a wiki, or a version, that
    * is not there, and for a listing of the site in a form the library does not know.
    */
  def parts(version: HistoryVersion, wiki: String): Vector[PartFile] =
    sourceParts.parts(version, wiki)

  /** The file of `part`.
    *
    * Of a folder it is the file where it lies: [[DumpError.NoFile]], naming its place, when it is
    * not there, and [[DumpError.Mismatch]] when its size is no longer `part.size`.
    *
    * Of the site it is downloaded unless [[kept]] has it, and then the site is asked nothing. A
    * kept file of another size than `part.size` is downloaded again and replaced; without that size
    * it is taken as it is. It fails with [[DumpError.NoFile]] when the site does not have the file,
    * [[DumpError.Http]] when it refuses, [[DumpError.Damaged]] when the body breaks off or neither
    * the listing nor the answer gives a length to check it by, and [[DumpError.Mismatch]] when its
    * length is not the listed or the announced one. A connection that never opens is sttp's
    * `SttpClientException`, a failure to read or write the folder an `IOException`. An interrupt of
    * the thread gives an `InterruptedException`, or, once the body has started to arrive, the
    * `IOException` of that read. Nothing of the download is then kept, and a file that was there
    * stays.
    */
  def file(part: PartFile): HistoryPart = file(part, _ => ())

  /** The same, telling `seen` how many bytes of a download have come so far, at each piece of it;
    * nothing when there is no download: [[kept]] has the file, or the source is a folder. A failure
    * of `seen` ends the download.
    */
  def file(part: PartFile, seen: Long => Unit): HistoryPart = sourceParts.file(part, seen)
