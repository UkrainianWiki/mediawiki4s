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
  * others. A list that cannot be written is left out without a failure, and the older one is
  * removed when it describes a file otherwise, since a newer file may come beside it; a file is
  * then hashed each time it is read. Nothing else is ever removed.
  *
  * Two programs may use one folder without a lock. Each looks again after its own renaming: the one
  * that keeps a list at the files, the one that downloads a file at the list. So whichever comes
  * second sees the other. When the list has another checksum for the file since the download began,
  * the file does not stay, and the download is a [[DumpError.Mismatch]]. What stays open is a
  * process killed, interrupted or failing to read between its renaming and that look, and a list
  * that gave another checksum already when the download began, which is not noticed: an older file
  * of the same size can then lie under a newer list. An older list that can neither be replaced nor
  * removed stays open too: a newer file of that size can lie under it. One of another size is
  * downloaded again. And between the look at a file and its removal another program may put its own
  * in the place, which is then removed: that costs a download or a [[DumpError.NoFile]], never
  * wrong pages.
  *
  * `placing` and `placed` are told of a download or a list just before and just after its renaming,
  * so that a spec can hold it there.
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
    val written = PartialFile.write(SiteLayout.in(root, folder.parts), file.name) { partial =>
      val digest = Sha256.digest()
      val downloaded =
        PartialFile.download(http, address, partial, file.bytes)(digest.update(_, 0, _))
      if downloaded.length != file.bytes || Sha256.text(digest) != file.sha256 then
        throw DumpError.Mismatch(file.name)
      if overtaking.isDefined then throw DumpError.Mismatch(file.name)
      placing()
      // The renaming keeps it.
      CheckedFile.stateOf(partial)
    }
    placed()
    if overtaking.isDefined then
      written.foreach(state => removeStill(CheckedFile(place(folder, file), state)))
      throw DumpError.Mismatch(file.name)

  /** Keeps `sums`, the list of the run in `folder`, which has these `files`. Those that it
    * describes otherwise than the one kept before are looked at just before it is replaced, and
    * once more after, since another program may have placed one meanwhile. When `sums` cannot be
    * written, a kept list that describes one of them otherwise is removed.
    */
  def keepSums(folder: ContentFolder, sums: Array[Byte], files: Vector[ContentFile]): Unit =
    try
      def changedSince(kept: Map[String, String]): Vector[ContentFile] =
        files.filterNot(file => kept.get(file.name).contains(file.sha256))
      val changed = changedSince(keptSums(folder))
      val right = changed.flatMap(rightOrRemoved(folder, _, Set.empty)).toSet
      // Another program may have kept a list of its own since: the last one before ours counts too.
      val replaced =
        PartialFile.write(SiteLayout.in(root, folder.parts), ContentFolder.SumsName) { partial =>
          Files.write(partial, sums): Unit
          placing()
          keptSums(folder)
        }
      placed()
      (changed ++ changedSince(replaced)).distinct.foreach(rightOrRemoved(folder, _, right))
    catch case _: IOException => removeOtherSums(folder, files)

  /** Removes the kept list when it gives another checksum for one of `files`. */
  private def removeOtherSums(folder: ContentFolder, files: Vector[ContentFile]): Unit =
    val kept = keptSums(folder)
    if files.exists(file => kept.get(file.name).exists(_ != file.sha256)) then
      try Files.deleteIfExists(SiteLayout.in(root, folder.sums)): Unit
      catch case _: IOException => () // left as it is: see above, what stays open

  /** What lies in the place of `file` when it has its length and its checksum, which is not taken
    * again of one that was found `right` before; anything else there is removed.
    */
  private def rightOrRemoved(
      folder: ContentFolder,
      file: ContentFile,
      right: Set[CheckedFile]
  ): Option[CheckedFile] =
    val path = place(folder, file)
    try
      CheckedFile.stateOf(path).map(CheckedFile(path, _)).filter { found =>
        val isRight = right.contains(found) ||
          (found.state.size == file.bytes && Sha256.of(path) == file.sha256)
        if !isRight then removeStill(found)
        isRight
      }
    catch case _: NoSuchFileException => None // removed by another program

  /** Removes `file` unless another one, of another program, has its place by now. */
  private def removeStill(file: CheckedFile): Unit =
    if CheckedFile.stateOf(file.path).contains(file.state) then
      Files.deleteIfExists(file.path): Unit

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
