package ua.org.wikimedia.mediawiki4s.dumps

/** Why a database dump could not be read. The messages name files, statuses, tables and columns
  * only.
  */
sealed abstract class DumpError(message: String) extends RuntimeException(message)

object DumpError:

  /** The server refused the request, or kept failing. */
  final case class Http(status: Int, address: String)
      extends DumpError(s"HTTP $status from $address")

  /** The file is not published (yet), or is not in the folder a run is read from, or that folder of
    * dumps is itself not there and is what `path` names.
    */
  final case class NoFile(path: String) extends DumpError(s"no such dump file or folder: $path")

  /** The file does not read as what it should be, or nothing tells whether all of it has come. */
  final case class Damaged(what: String) extends DumpError(s"damaged dump: $what")

  /** The run does not list the table (this wiki, or this run, has none), or it lists the table but
    * had not finished it when its status was read. `run` names the run, and the folder when it is
    * read from one ([[DumpSource.Folder]], [[DumpFolder]]); when the file of the table lies there
    * all the same, it says after them that the kept status does not list the table as finished.
    */
  final case class NoTable(table: String, run: String)
      extends DumpError(s"no table $table in the run $run")

  /** The table's dump has no such column: its schema is older or newer than the library's. */
  final case class NoColumn(table: String, column: String)
      extends DumpError(s"the $table table has no column $column")

  /** A file, downloaded or found in a folder, is not the one the site describes: it has another
    * size than the site gives for it (in a run's status, a listing or the answer itself), or
    * another checksum where the site gives one. `file` is the name of a downloaded one and the
    * whole path of one in a folder.
    */
  final case class Mismatch(file: String)
      extends DumpError(s"$file is not the file the site describes: another size or checksum")
