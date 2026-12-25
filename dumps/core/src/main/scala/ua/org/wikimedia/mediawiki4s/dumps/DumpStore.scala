package ua.org.wikimedia.mediawiki4s.dumps

import java.io.IOException
import java.nio.file.{Files, NoSuchFileException, Path}
import java.security.MessageDigest
import java.util.HexFormat

/** Keeps downloaded dump files under the folder `root`, so that a table read again is not
  * downloaded again. They lie as at the dumps' site: a table at
  * `{db}/{yyyyMMdd}/{db}-{yyyyMMdd}-{table}.sql.gz`, the site info beside it as
  * `{db}-{yyyyMMdd}-siteinfo-namespaces.json.gz`, and the status of each run that the
  * [[DatabaseDumps]] reads as `dumpstatus.json`. So [[DumpFolder]] opens the runs without the site,
  * and a run's folder can be copied to or from another copy of the site as it is. Files that an
  * older version kept in `root` itself, with a SHA-1 in their names, are neither read nor removed.
  *
  * A download goes to a temporary file of its own in the same folder (`.mediawiki4s-*.part`), is
  * checked against the size and SHA-1 of the run's status and only then renamed, so a file under a
  * dump's name is whole, also when a process is killed or two use one folder. A download that fails
  * is removed and starts over the next time: none is resumed. A process that is killed can leave
  * its `.part` file, which is never read and is safe to delete.
  *
  * The kept status tells which file is there, since a table that the site makes again has the old
  * one's name. Before a status is kept, every file of the run that it describes otherwise than the
  * one kept before is removed: a file with the SHA-1 of the kept status is known, any other of the
  * announced size is hashed, once. A stop on the way leaves the older status and fewer files, which
  * the next read of the run repairs. Nothing else is ever removed, so the folder grows until its
  * owner clears it.
  *
  * A table made again at the site is so closed to [[DumpFolder]] until it is read online once. A
  * status that cannot be written is left out, without a failure; a table's file that cannot be
  * written fails its read. A kept file is readable by its owner only (it is made with
  * `Files.createTempFile`), so a folder is not shared between accounts. Two mirrors with different
  * files do not share a folder either: each would remove the other's.
  */
final class DumpStore(root: Path):
  import DumpStore.*

  /** The kept file of `dump` in the folder `run`, downloaded when it is not there or is not the
    * announced one: it has another size, or the kept status does not give it the announced SHA-1
    * and its own is another. A missing file is [[DumpError.NoFile]], a refusal [[DumpError.Http]],
    * a body that breaks off [[DumpError.Damaged]] and one that is not the announced file
    * [[DumpError.Mismatch]], as is one that another process's newer status describes otherwise by
    * the time it has come; a failure to write to the folder stays the `IOException` it is, and a
    * connection that never opens stays sttp's `SttpClientException`.
    */
  private[dumps] def file(http: Http, dump: TableDump, run: Vector[String]): Path =
    val name = fileName(dump)
    val file = SiteLayout.in(root, run :+ name)
    val described = keptEntry(run, dump)
    if !isAnnounced(file, dump, described) then
      PartialFile.write(SiteLayout.in(root, run), name) { partial =>
        download(http, dump, name, partial)
        val now = keptEntry(run, dump)
        if now != described && now.exists(!_.hasSha1Of(dump)) then throw DumpError.Mismatch(name)
      }
    file

  /** Keeps `bytes`, the `status` of the run in the folder `run`, replacing an older one, after the
    * files that it describes otherwise are removed.
    */
  private[dumps] def keepStatus(run: Vector[String], bytes: Array[Byte], status: RunStatus): Unit =
    val kept = keptStatus(run)
    status.files.filterNot(dump => entry(kept, dump).exists(_.hasSha1Of(dump))).foreach { dump =>
      val file = SiteLayout.in(root, run :+ fileName(dump))
      if !isAnnounced(file, dump, None) then Files.deleteIfExists(file): Unit
    }
    PartialFile.write(SiteLayout.in(root, run), SiteLayout.StatusName)(
      Files.write(_, bytes): Unit
    )

  /** The kept status of the run in the folder `run`. One that cannot be read counts as none: its
    * files are then hashed.
    */
  private def keptStatus(run: Vector[String]): Option[RunStatus] =
    try RunStatus.kept(root, run)
    catch case _: (DumpError.Damaged | IOException) => None

  /** What the kept status of `run` says of the file of `dump`. */
  private def keptEntry(run: Vector[String], dump: TableDump): Option[TableDump] =
    entry(keptStatus(run), dump)

object DumpStore:

  /** `$XDG_CACHE_HOME/mediawiki4s/dumps`, or `~/.cache/mediawiki4s/dumps` without it. */
  def defaultFolder(env: Map[String, String]): Path =
    CacheFolder.of("dumps", env)

  /** The store in [[defaultFolder]] of the process's environment. Its files stay there until they
    * are removed by hand, or the site has made them again.
    */
  def default: DumpStore = DumpStore(defaultFolder(sys.env))

  /** The name of `dump`'s file, the last part of its address. It comes from the site's status:
    * [[SiteLayout.in]] refuses one that would lead out of the folder.
    */
  private def fileName(dump: TableDump): String = dump.address.path.lastOption.getOrElse("")

  private def entry(status: Option[RunStatus], dump: TableDump): Option[TableDump] =
    status.flatMap(_.files.find(_.name == dump.name))

  /** Whether `file` is there and is the one of `dump`: it has the size, and the SHA-1 by what is
    * `described` of it, else its own.
    */
  private def isAnnounced(file: Path, dump: TableDump, described: Option[TableDump]): Boolean =
    try
      Files.isRegularFile(file) && Files.size(file) == dump.size &&
        (described.exists(_.hasSha1Of(dump)) || dump.hasSha1(TableDump.sha1(file)))
    catch case _: NoSuchFileException => false // removed by another process

  private def download(http: Http, dump: TableDump, name: String, partial: Path): Unit =
    val digest = MessageDigest.getInstance("SHA-1")
    val downloaded =
      PartialFile.download(http, dump.address, partial, dump.size)(digest.update(_, 0, _))
    val sha1 = HexFormat.of().formatHex(digest.digest())
    if downloaded.length != dump.size || !dump.hasSha1(sha1) then throw DumpError.Mismatch(name)
