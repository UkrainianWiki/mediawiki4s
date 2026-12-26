package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{IOException, InputStream}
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
  * one's name. When a status is kept, every file of the run that it describes otherwise than the
  * one kept before is removed, unless it is the announced one after all: a file with the SHA-1 of
  * the kept status is known, any other of the announced size is hashed, before the status is
  * written and again after it. So files put here by hand without their status are all hashed when
  * their run is first read, and at each read of the run while its status cannot be written: copy
  * `dumpstatus.json` along with the files. A stop before the status is written leaves the older one
  * and fewer files, which the next read of the run repairs. Nothing else is ever removed, so the
  * folder grows until its owner clears it.
  *
  * Two programs may use one folder without a lock. Each looks again after its own renaming: the one
  * that keeps a status at the files, the one that downloads a file at the status. So whichever
  * comes second sees the other, and a file of an older status is removed. The other's new file may
  * be removed too, which costs a download or a [[DumpError.NoFile]], never wrong rows. A file that
  * another takes the place of between its check and its opening is not read either: it is checked
  * again ([[CheckedFile]]). What stays open is a process killed, or failing to read, between its
  * renaming and that look, and an older status and its file placed in the moment before another
  * program's renaming: an older file of the same size can then stay under a newer status.
  *
  * A table made again at the site is so closed to [[DumpFolder]] until it is read online once. A
  * status that cannot be written is left out, without a failure; a table's file that cannot be
  * written fails its read. A kept file is readable by its owner only (it is made with
  * `Files.createTempFile`), so a folder is not shared between accounts. Two mirrors with different
  * files do not share a folder either: each would remove the other's.
  */
private[dumps] final class DumpStore(root: Path, at: DumpStore.Step => Unit):
  import DumpStore.*

  /** The store of the files under `root`. */
  def this(root: Path) = this(root, _ => ())

  /** The kept file of `dump` in the folder `run`, opened: the very file that [[checked]] gave, also
    * when another program puts another one in its place meanwhile ([[CheckedFile.open]]). One that
    * is gone by then is [[DumpError.NoFile]], naming its place.
    */
  def open(http: Http, dump: TableDump, run: Vector[String]): InputStream =
    val name = fileName(dump)
    try CheckedFile.open(name, () => at(Step.Checked(name)))(checked(http, dump, run))
    catch
      case _: NoSuchFileException =>
        throw DumpError.NoFile(SiteLayout.in(root, run :+ name).toString)

  /** The kept file of `dump` in the folder `run`, downloaded when it is not there or is not the
    * announced one: it has another size, or the kept status does not give it the announced SHA-1
    * and its own is another. A missing file is [[DumpError.NoFile]], a refusal [[DumpError.Http]],
    * a body that breaks off [[DumpError.Damaged]] and one that is not the announced file
    * [[DumpError.Mismatch]], as is one that another program's status, kept during the download,
    * describes otherwise. Only a status that changed during the download is noticed: one that was
    * there before and describes another file is not, since a run whose own status could not be
    * written is still read. A failure to write to the folder stays the `IOException` it is, and a
    * connection that never opens stays sttp's `SttpClientException`.
    */
  def checked(http: Http, dump: TableDump, run: Vector[String]): CheckedFile =
    val name = fileName(dump)
    val file = SiteLayout.in(root, run :+ name)
    // Before the status is read: a newer file is placed only after its status, so a file seen before
    // an older status is not the newer one.
    val there = CheckedFile.stateOf(file)
    val described = keptEntry(run, dump)
    val state = there.filter(_ => isAnnounced(file, dump, described)).getOrElse {
      val written = PartialFile.write(SiteLayout.in(root, run), name) { partial =>
        download(http, dump, name, partial)
        if overtaking(run, dump, described).isDefined then throw DumpError.Mismatch(name)
        at(Step.Written(name))
        // The renaming keeps it.
        CheckedFile.stateOf(partial)
      }
      at(Step.Placed(name))
      overtaking(run, dump, described).foreach { newer =>
        removeUnlessAnnounced(file, newer)
        throw DumpError.Mismatch(name)
      }
      written.getOrElse(throw NoSuchFileException(file.toString))
    }
    CheckedFile(file, state)

  /** What the kept status says of the file of `dump` when it says so since it `described` it, and
    * means another file.
    */
  private def overtaking(
      run: Vector[String],
      dump: TableDump,
      described: Option[TableDump]
  ): Option[TableDump] =
    keptEntry(run, dump).filter(now => !described.contains(now) && !now.hasSha1Of(dump))

  /** Keeps `bytes`, the `status` of the run in the folder `run`, replacing an older one. The files
    * that it describes otherwise are removed just before, all hashing done, and looked for once
    * more after, since another program may have placed one meanwhile.
    */
  def keepStatus(run: Vector[String], bytes: Array[Byte], status: RunStatus): Unit =
    def place(dump: TableDump): Path = SiteLayout.in(root, run :+ fileName(dump))
    val changed = changedSince(keptStatus(run), status)
    val stale = changed.map(dump => place(dump) -> dump).filterNot(isAnnounced(_, _, None))
    stale.foreach((file, _) => Files.deleteIfExists(file): Unit)
    // Another program may have kept a status of its own since: the last one before ours counts too.
    val replaced = PartialFile.write(SiteLayout.in(root, run), SiteLayout.StatusName) { partial =>
      Files.write(partial, bytes): Unit
      at(Step.Written(SiteLayout.StatusName))
      keptStatus(run)
    }
    at(Step.Placed(SiteLayout.StatusName))
    (changed ++ changedSince(replaced, status)).distinct
      .foreach(dump => removeUnlessAnnounced(place(dump), dump))

  /** The kept status of the run in the folder `run`. One that cannot be read counts as none: its
    * files are then hashed.
    */
  private def keptStatus(run: Vector[String]): Option[RunStatus] =
    try RunStatus.kept(root, run)
    catch case _: (DumpError.Damaged | IOException) => None

  /** What the kept status of `run` says of the file of `dump`. */
  private def keptEntry(run: Vector[String], dump: TableDump): Option[TableDump] =
    entry(keptStatus(run), dump)

private[dumps] object DumpStore:

  /** Where the writing or the opening of the file `name` is, told so that a spec can hold it there.
    */
  private[dumps] enum Step:

    /** The temporary file is whole and is renamed next. */
    case Written(name: String)

    /** The file has its name; what follows is checked next. */
    case Placed(name: String)

    /** The file was checked and is opened next. */
    case Checked(name: String)

  /** The name of `dump`'s file, the last part of its address. It comes from the site's status:
    * [[SiteLayout.in]] refuses one that would lead out of the folder.
    */
  private def fileName(dump: TableDump): String = dump.address.path.lastOption.getOrElse("")

  private def entry(status: Option[RunStatus], dump: TableDump): Option[TableDump] =
    status.flatMap(_.files.find(_.name == dump.name))

  /** The files that `status` describes otherwise than the `kept` one, or that it lacks. */
  private def changedSince(kept: Option[RunStatus], status: RunStatus): Vector[TableDump] =
    status.files.filterNot(dump => entry(kept, dump).exists(_.hasSha1Of(dump)))

  /** Whether `file` is there and is the one of `dump`: it has the size, and the SHA-1 by what is
    * `described` of it, else its own.
    */
  private def isAnnounced(file: Path, dump: TableDump, described: Option[TableDump]): Boolean =
    try
      Files.isRegularFile(file) && Files.size(file) == dump.size &&
        (described.exists(_.hasSha1Of(dump)) || dump.hasSha1(TableDump.sha1(file)))
    catch case _: NoSuchFileException => false // removed by another process

  /** Removes `file`, unless its own SHA-1 is that of `dump`. */
  private def removeUnlessAnnounced(file: Path, dump: TableDump): Unit =
    if !isAnnounced(file, dump, None) then Files.deleteIfExists(file): Unit

  private def download(http: Http, dump: TableDump, name: String, partial: Path): Unit =
    val digest = MessageDigest.getInstance("SHA-1")
    val downloaded =
      PartialFile.download(http, dump.address, partial, dump.size)(digest.update(_, 0, _))
    val sha1 = HexFormat.of().formatHex(digest.digest())
    if downloaded.length != dump.size || !dump.hasSha1(sha1) then throw DumpError.Mismatch(name)
