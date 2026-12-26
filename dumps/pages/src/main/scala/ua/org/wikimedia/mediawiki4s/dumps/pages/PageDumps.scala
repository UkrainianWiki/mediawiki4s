package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.dumps.*

/** The content file exports of `source`: the site's
  * (https://dumps.wikimedia.org/other/mediawiki_content_current/, described at
  * https://wikitech.wikimedia.org/wiki/MediaWiki_Content_File_Exports) or those in a folder of the
  * same layout. A run has every page of a wiki, of all namespaces, with its newest revision; there
  * is one a month, and the site keeps the newest few.
  *
  * Of a [[DumpSource.Site]] that keeps files, a run's files are downloaded into its folder, each
  * when it is first read, and used again as long as the site lists the same checksum and size. The
  * run's list of files, `SHA256SUMS`, is kept beside them, so that the folder can be read as a
  * [[DumpSource.Folder]]. Files put there by hand without that list are hashed when their run is
  * opened. Of a site that keeps none a file is read as it streams, and its checksum is compared at
  * its end.
  *
  * One `PageDumps` asks the site one thing at a time, also when several threads use it: a call
  * waits for the one before it, a download and a file that streams included. So the functions given
  * to a read of a run that streams must ask the same `PageDumps`, or a run of it, for nothing, its
  * `head` included: that is an `IllegalStateException`, on the caller's thread and on those of the
  * read. (From a thread that such a function starts and waits for, it would wait for ever.) Ask
  * before the read. A refusal is [[DumpError.Http]]; a connection that never opens stays sttp's
  * `SttpClientException`, after the attempts of `http`.
  *
  * Of a [[DumpSource.Folder]] nothing is asked of the network (`http` is not used) and nothing is
  * written. A folder that is itself not there, or has no `other/mediawiki_content_current`, is
  * [[DumpError.NoFile]], naming what is missing.
  */
final class PageDumps(http: Http, source: DumpSource):

  private val content = ContentParts.of(http, source)

  /** The days of the runs of `wiki` (`{language}.{project}`), the newest first, finished or not. A
    * wiki that has no folder is [[DumpError.NoFile]], which names it: not every wiki has these
    * files, and no other dump is read in their place.
    */
  def runs(wiki: String): Vector[LocalDate] =
    val database = DatabaseDumps.database(wiki)
    content.runs(database).getOrElse(throw none(wiki, "content files"))

  /** `wiki`'s run of `date`; [[DumpError.NoFile]] when it has no `SHA256SUMS`, which is written
    * once all files are there. A list that does not read, or names what is no file of the run or
    * files whose pages overlap, is [[DumpError.Damaged]]. In a folder a listed file that is not
    * there is [[DumpError.NoFile]].
    */
  def run(wiki: String, date: LocalDate): PageRun =
    opened(wiki, date).getOrElse {
      throw DumpError.NoFile(content.place(ContentFolder(DatabaseDumps.database(wiki), date).sums))
    }

  /** The newest finished run of `wiki`; one without `SHA256SUMS` is passed over. A wiki without a
    * finished run is [[DumpError.NoFile]], as one without a folder is in [[runs]]. Any other
    * failure of [[run]] is one here too, so that no older run is given unnoticed.
    */
  def latest(wiki: String): PageRun =
    runs(wiki).iterator
      .flatMap(opened(wiki, _))
      .nextOption()
      .getOrElse(throw none(wiki, "finished content files"))

  private def opened(wiki: String, date: LocalDate): Option[PageRun] =
    val folder = ContentFolder(DatabaseDumps.database(wiki), date)
    content
      .files(folder)
      .map(files => PageRun(wiki, date, files, files.map(content.source(folder, _))))

  /** That `wiki` has no `files`, with the place where its folder is or would be. */
  private def none(wiki: String, files: String): DumpError =
    val place = content.place(SiteLayout.Content :+ DatabaseDumps.database(wiki))
    DumpError.NoFile(s"$place (no $files of $wiki)")
