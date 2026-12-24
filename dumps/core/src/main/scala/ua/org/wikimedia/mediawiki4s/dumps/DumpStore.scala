package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{IOException, InputStream, OutputStream}
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}
import java.security.MessageDigest
import java.util.{HexFormat, Locale}

import scala.annotation.tailrec
import scala.util.Using

/** Keeps downloaded dump files in `folder`, so that a table read again is not downloaded again.
  * Each is named by the site's name for it and its published SHA-1
  * (`{db}-{date}-{table}.{sha1}.sql.gz`, the site info's
  * `{db}-{date}-siteinfo-namespaces.{sha1}.json.gz`, the SHA-1 in lower case), so that one name is
  * only ever one content: a file the site makes again under its name, or another of a mirror
  * sharing the folder, is kept beside the older one, which stays until its owner deletes it. A
  * download goes to a temporary file of its own in the same folder (`.mediawiki4s-*.part`), is
  * checked against the size and SHA-1 of the run's status and only then renamed, so a file under a
  * dump's name is complete; a kept file is checked by its size only. A download that fails is
  * removed and starts over the next time: none is resumed. Nothing else is ever removed
  * automatically, so the folder grows with every file read until its owner clears it. A kept file
  * is readable by its owner only (it is made with `Files.createTempFile`), so a folder is not
  * shared between accounts. A process that is killed can leave its temporary `.part` file, which is
  * never read and is safe to delete.
  *
  * The status of each run that its [[DatabaseDumps]] reads is kept too, as
  * `{db}-{date}-dumpstatus.json`, replaced when it is read again: [[DumpFolder]] opens the runs of
  * the folder from these files alone. A status that cannot be written is left out, without a
  * failure; a table's file that cannot be written fails its read.
  *
  * The kept status is replaced by the site's newer one before any new file is downloaded. So a
  * table made again at the site, or a job running there again, closes the older kept file to
  * [[DumpFolder]] ([[DumpError.Mismatch]], or [[DumpError.NoTable]]) until the table is read online
  * once, or the status is deleted. The status's name holds the run and not the site, so two roots
  * that share a folder overwrite each other's status.
  */
final class DumpStore(folder: Path):
  import DumpStore.*

  /** The kept file of `dump`, downloaded when it is not there or has another size. A missing file
    * is [[DumpError.NoFile]], a refusal [[DumpError.Http]], a body that breaks off
    * [[DumpError.Damaged]] and one that is not the announced file [[DumpError.Mismatch]]; a failure
    * to write to the folder stays the `IOException` it is, and a connection that never opens stays
    * sttp's `SttpClientException`.
    */
  private[dumps] def file(http: Http, dump: TableDump): Path =
    val name = fileName(dump)
    val hash = dump.sha1.toLowerCase(Locale.ROOT)
    val suffix = Suffixes.find(name.endsWith).getOrElse(Suffix)
    val kept = folder.resolve(s"${name.stripSuffix(suffix)}.$hash$suffix")
    if !(Files.isRegularFile(kept) && Files.size(kept) == dump.size) then
      download(http, dump, name, kept)
    kept

  /** Keeps `bytes`, a run's status, under `name` in the folder, replacing an older one. */
  private[dumps] def keepStatus(name: String, bytes: Array[Byte]): Unit =
    requirePlain(name, s"$name: not the name of a file")
    Files.createDirectories(folder): Unit
    val partial = Files.createTempFile(folder, PartialPrefix, PartialSuffix)
    try
      Files.write(partial, bytes): Unit
      Files.move(partial, folder.resolve(name), ATOMIC_MOVE, REPLACE_EXISTING): Unit
    finally Files.deleteIfExists(partial): Unit

  private def download(http: Http, dump: TableDump, name: String, target: Path): Unit =
    Files.createDirectories(folder): Unit
    val partial = Files.createTempFile(folder, PartialPrefix, PartialSuffix)
    try
      val response = http.stream(dump.address)(receive(_, partial, dump.size))
      DatabaseDumps.streamed(response, dump.address) match
        case Received.Whole(sha1) if sha1.equalsIgnoreCase(dump.sha1) =>
          Files.move(partial, target, ATOMIC_MOVE, REPLACE_EXISTING): Unit
        case Received.Whole(_) | Received.WrongSize             => throw DumpError.Mismatch(name)
        case Received.Broken(error) if !Http.interrupted(error) =>
          throw DumpError.Damaged(s"${dump.address}: cut short (${error.getClass.getSimpleName})")
        case Received.Broken(error)    => throw error
        case Received.Unwritten(error) => throw error
    finally Files.deleteIfExists(partial): Unit

object DumpStore:

  /** `$XDG_CACHE_HOME/mediawiki4s/dumps`, or `~/.cache/mediawiki4s/dumps` without it. */
  def defaultFolder(env: Map[String, String]): Path =
    CacheFolder.of("dumps", env)

  /** The store in [[defaultFolder]] of the process's environment. Its files stay there until they
    * are removed by hand.
    */
  def default: DumpStore = DumpStore(defaultFolder(sys.env))

  private val Suffix = ".sql.gz"

  /** The ends of the names of the files kept: a table's, and the site info's. */
  private val Suffixes = Vector(Suffix, SiteInfoFile.Suffix)

  private val PartialPrefix = ".mediawiki4s-"
  private val PartialSuffix = ".part"

  /** The bytes read from the network at a time. */
  private val BufferSize = 1 << 16

  /** How a body arrived. A failure is a value, so that the HTTP client does not take one of the
    * disk for one of the connection.
    */
  private enum Received:
    case Whole(sha1: String)
    case WrongSize
    case Broken(error: IOException)
    case Unwritten(error: IOException)

  /** The name of `dump`'s file, the last part of its address. The name comes from the site's
    * status, so one that would lead out of the folder is refused.
    */
  private def fileName(dump: TableDump): String =
    val name = dump.address.path.lastOption.getOrElse("")
    requirePlain(name, s"${dump.address}: not the address of a file")
    name

  /** Fails as [[DumpError.Damaged]], saying `what`, unless `name` is a file's name alone. */
  private def requirePlain(name: String, what: String): Unit =
    if name.isEmpty || Path.of(name).getFileName.toString != name then throw DumpError.Damaged(what)

  /** Writes `in` to `partial` while it is no longer than `size`, taking its SHA-1. */
  private def receive(in: InputStream, partial: Path, size: Long): Received =
    val digest = MessageDigest.getInstance("SHA-1")
    val buffer = new Array[Byte](BufferSize)

    @tailrec
    def copy(out: OutputStream, total: Long): Received =
      val read =
        try Right(in.read(buffer))
        catch case e: IOException => Left(e)
      read match
        case Left(error) => Received.Broken(error)
        case Right(-1)   =>
          if total == size then Received.Whole(HexFormat.of().formatHex(digest.digest()))
          else Received.WrongSize
        case Right(count) if total + count > size => Received.WrongSize
        case Right(count)                         =>
          out.write(buffer, 0, count)
          digest.update(buffer, 0, count)
          copy(out, total + count)

    try Using.resource(Files.newOutputStream(partial))(copy(_, 0L))
    catch case e: IOException => Received.Unwritten(e)
