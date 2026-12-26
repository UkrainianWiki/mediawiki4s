package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.{IOException, InputStream}
import java.nio.file.{Files, NoSuchFileException, Path}

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.dumps.*

/** Keeps the site's content files under the folder `root`, each where the site has it, with their
  * run's `SHA256SUMS` beside them, so that the folder can be read as a [[DumpSource.Folder]].
  *
  * A download goes to a temporary file of its own (`.mediawiki4s-*.part`), is checked by its length
  * and its checksum and only then renamed, so a file under its name is whole. The kept list tells
  * which file is there without reading it: before a list takes the place of an older one, or of
  * none, the files that the older one does not describe so are hashed, and removed when they are
  * others. A list that cannot be written is left out without a failure; a file is then hashed each
  * time it is read. Nothing else is ever removed.
  *
  * Two programs may use one folder without a lock. The one that keeps a newer list looks at the
  * files first, and the one that downloads looks at the list just before and just after its
  * renaming: when that has another checksum for the file since the download began, the file does
  * not stay, and the download is a [[DumpError.Mismatch]]. What stays open is a process killed
  * between its renaming and that look, which can leave an older file under a newer list; one of
  * another size is downloaded again.
  *
  * `placing` and `placed` are told of a download just before and just after its renaming, so that a
  * spec can hold it there.
  */
private[pages] final class ContentStore(root: Path, placing: () => Unit, placed: () => Unit):

  /** The store of the files under `root`. */
  def this(root: Path) = this(root, () => (), () => ())

  /** The kept `file` of the run in `folder`, opened, the very one that was checked; `download` puts
    * it there first when it is not.
    */
  def open(folder: ContentFolder, file: ContentFile)(download: => Unit): InputStream =
    try
      CheckedFile.open(file.name, () => ()) {
        find(folder, file).getOrElse {
          download
          find(folder, file).getOrElse(throw DumpError.Mismatch(file.name))
        }
      }
    catch case _: NoSuchFileException => throw DumpError.NoFile(place(folder, file).toString)

  /** The kept `file`: it has the length, and the checksum by the kept list, else its own. */
  def find(folder: ContentFolder, file: ContentFile): Option[CheckedFile] =
    val path = place(folder, file)
    // Looked at before the list: a file that is seen before an older list is not a newer one.
    for
      state <- CheckedFile.stateOf(path)
      if state.size == file.bytes &&
        (keptSums(folder).get(file.name).contains(file.sha256) || Sha256.of(path) == file.sha256)
    yield CheckedFile(path, state)

  /** Downloads `file` from `address`; what is not the file described is [[DumpError.Mismatch]], as
    * is one that a list kept meanwhile describes otherwise, and nothing of it is kept.
    */
  def download(http: Http, address: Uri, folder: ContentFolder, file: ContentFile): Unit =
    val described = keptSums(folder).get(file.name)
    // The checksum of a newer list, kept by another program since the download began.
    def overtaking: Option[String] =
      keptSums(folder).get(file.name).filter(now => now != file.sha256 && !described.contains(now))
    PartialFile.write(SiteLayout.in(root, folder.parts), file.name) { partial =>
      val digest = Sha256.digest()
      val downloaded =
        PartialFile.download(http, address, partial, file.bytes)(digest.update(_, 0, _))
      if downloaded.length != file.bytes || Sha256.text(digest) != file.sha256 then
        throw DumpError.Mismatch(file.name)
      if overtaking.isDefined then throw DumpError.Mismatch(file.name)
      placing()
    }
    placed()
    overtaking.foreach { newer =>
      val path = place(folder, file)
      // The other program may have put its own file there by now.
      if Sha256.of(path) != newer then Files.deleteIfExists(path): Unit
      throw DumpError.Mismatch(file.name)
    }

  /** Keeps `sums`, the list of the run in `folder`, which has these `files`. */
  def keepSums(folder: ContentFolder, sums: Array[Byte], files: Vector[ContentFile]): Unit =
    try
      val before = keptSums(folder)
      for
        file <- files
        if !before.get(file.name).contains(file.sha256)
        path = place(folder, file)
        state <- CheckedFile.stateOf(path)
        if state.size != file.bytes || Sha256.of(path) != file.sha256
      do Files.deleteIfExists(path): Unit
      PartialFile.write(SiteLayout.in(root, folder.parts), ContentFolder.SumsName) { partial =>
        Files.write(partial, sums): Unit
      }
    catch case _: IOException => ()

  /** The checksums of the kept list, by name; none when it is not there or does not read. */
  private def keptSums(folder: ContentFolder): Map[String, String] =
    val path = SiteLayout.in(root, folder.sums)
    try
      folder
        .files(Files.readAllBytes(path), path.toString)(_ => 0L)
        .map(file => file.name -> file.sha256)
        .toMap
    catch case _: (IOException | DumpError.Damaged) => Map.empty

  private def place(folder: ContentFolder, file: ContentFile): Path =
    SiteLayout.in(root, folder.parts :+ file.name)
