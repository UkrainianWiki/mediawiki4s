package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8

import ua.org.wikimedia.mediawiki4s.cache.KeptFile

/** A file that is to be given the `text` in place of what it `was`. */
private[ui] final case class HeldWrite(file: String, was: HeldFile, text: String)

private[ui] object HeldWrite:

  /** Why the write of `file` failed, and those before it that are `left` as they were made. */
  final case class Failed(file: String, why: NotSaved, left: List[HeldWrite])

  /** Makes all the `writes` in their order. When one fails, those before it are undone, the last
    * first, until one cannot be: that and those before it are `left`.
    */
  def all(files: HeldFiles, writes: Vector[HeldWrite]): Either[Failed, Unit] =
    val began: Either[Failed, List[HeldWrite]] = Right(Nil)
    writes
      .foldLeft(began) { (before, one) =>
        before.flatMap(done =>
          files
            .replaceHeld(one.file, one.was.version.getOrElse(""), one.text.getBytes(UTF_8))
            .map(_ => one :: done)
            .left
            .map(why => Failed(one.file, why, done.dropWhile(isUndone(files, _))))
        )
      }
      .map(_ => ())

  /** Puts back what the file was; not over what somebody wrote since. */
  private def isUndone(files: HeldFiles, write: HeldWrite): Boolean =
    val version = KeptFile.digest(write.text)
    write.was match
      case HeldFile.Read(bytes) => files.replaceHeld(write.file, version, bytes).isRight
      case _                    => files.removeHeld(write.file, version).isRight
