package ua.org.wikimedia.mediawiki4s.dumps

import java.nio.file.{Files, Path}

import sttp.model.Uri

/** Where dump files are read from: the dumps' site ([[DumpSource.Site]]) or a folder in the site's
  * layout ([[DumpSource.Folder]]), such as the one mounted on Toolforge. A program chooses one for
  * a whole run ([[DumpSource.fromEnv]] finds it); a file that a folder lacks is
  * [[DumpError.NoFile]] and is never downloaded instead.
  */
sealed trait DumpSource:

  /** What a program tells its user: "the dumps' site", with its address when it is a mirror, or
    * "the dumps in {folder}".
    */
  def line: String

object DumpSource:

  /** The site at `root`, Wikimedia's or a mirror of it. Downloaded files are kept in the folder
    * `keptIn`, in the site's layout, each checked before it has its name there; without one a file
    * is read as it streams. The edit history files are always kept, so they need one.
    *
    * The folder grows until its owner clears it: only a table or a content file that the site has
    * made again is removed, when its run is next read. Programs of one account may use it at once.
    * It is not shared between accounts, since a kept file is readable by its owner only, nor
    * between two sites: where their files differ, each removes the other's, so a mirror needs a
    * folder other than [[defaultFolder]]. A folder that cannot be written fails the read of a table
    * or a content file that is not kept yet: then use the site [[streaming]]. A process that is
    * killed can leave a file `.mediawiki4s-*.part`, which is never read and is safe to delete.
    * Files put there by hand need their run's `dumpstatus.json` beside them (`SHA256SUMS` for the
    * content files), or they are hashed when the run is read.
    */
  final case class Site(root: Uri, keptIn: Option[Path]) extends DumpSource:

    def line: String =
      if root == DatabaseDumps.Root then "the dumps' site"
      else s"the dumps' site at ${root.toStringSafe()}"

    /** The same site, keeping nothing. */
    def streaming: Site = copy(keptIn = None)

  /** The files under the folder `root`, which is only read: nothing is asked of the network and
    * nothing is written. The size of a table's file is compared with its run's status, and with
    * `verify` its SHA-1 too, which reads the whole file once more ([[DumpFolder]]); of a content
    * file only the checksum is compared, with `verify`, since its list has no sizes.
    */
  final case class Folder(root: Path, verify: Boolean) extends DumpSource:

    def line: String = s"the dumps in $root"

  /** Where Toolforge has the dumps (https://wikitech.wikimedia.org/wiki/Help:Shared_storage). */
  val Mounted: Path = Path.of("/public/dumps/public")

  /** The variable that names a folder of dumps, or is [[TheSite]]. */
  private val Variable = "MEDIAWIKI4S_DUMPS"

  /** The value of [[Variable]] that means the site and no folder. */
  private val TheSite = "site"

  /** Wikimedia's site, its files kept in the [[defaultFolder]] of `env`. They stay there until they
    * are removed by hand, or the site has made them again.
    */
  def site(env: Map[String, String]): Site = Site(DatabaseDumps.Root, Some(defaultFolder(env)))

  /** The files under `root`, their SHA-1s not compared. */
  def folder(root: Path): Folder = Folder(root, false)

  /** The source by the environment of the process, `sys.env`. */
  def fromEnv(): DumpSource = fromEnv(sys.env)

  /** The folder that `MEDIAWIKI4S_DUMPS` of `env` names, or the [[site]] when it is the word `site`
    * (a folder of that name is `./site`); without it [[Mounted]] when that is a folder, else the
    * [[site]]. A variable that is set, and not empty, but names no folder is an
    * `IllegalArgumentException`. Nothing is downloaded here, and what a folder holds is not looked
    * at. A mounted folder that cannot be reached at that moment reads as not there, so the site is
    * taken; with the variable set to it, that fails instead.
    */
  def fromEnv(env: Map[String, String]): DumpSource = fromEnv(env, Mounted)

  /** The same with the mounted folder looked for at `mounted`. */
  private[mediawiki4s] def fromEnv(env: Map[String, String], mounted: Path): DumpSource =
    env.get(Variable).filter(_.nonEmpty) match
      case Some(TheSite)                      => site(env)
      case Some(named)                        => namedFolder(Path.of(named))
      case None if Files.isDirectory(mounted) => folder(mounted)
      case None                               => site(env)

  private def namedFolder(named: Path): Folder =
    if Files.isDirectory(named) then folder(named)
    else throw IllegalArgumentException(s"$Variable names no folder: $named")

  /** `$XDG_CACHE_HOME/mediawiki4s/dumps` of `env`, or `~/.cache/mediawiki4s/dumps` without it. */
  def defaultFolder(env: Map[String, String]): Path = CacheFolder.of("dumps", env)
