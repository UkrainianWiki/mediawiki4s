package ua.org.wikimedia.mediawiki4s.id

/** A deleted file version's id (`filearchive.fa_id`, the `fileids` of `undelete`); not a page's or
  * a revision's id. An opaque type over `Long`: the compiler tells it from any other number and
  * refuses one for the other, while the program holds it as a plain `long`, so it costs nothing. It
  * compares with a deleted file id only: `==` with another id or a plain number does not compile.
  * It is sent and read as the number it is (`core`'s `json.IdCodecs`).
  */
opaque type FileArchiveId = Long

object FileArchiveId:
  def apply(id: Long): FileArchiveId = id

  extension (id: FileArchiveId) def value: Long = id

  /** The number, so that a pattern can match an id: `case FileArchiveId(7001L) =>`. */
  def unapply(id: FileArchiveId): Some[Long] = Some(id)

  given Ordering[FileArchiveId] = Ordering.Long

  /** A deleted file id compares with a deleted file id; without this, `==` with another id would
    * compile.
    */
  given CanEqual[FileArchiveId, FileArchiveId] = CanEqual.derived
