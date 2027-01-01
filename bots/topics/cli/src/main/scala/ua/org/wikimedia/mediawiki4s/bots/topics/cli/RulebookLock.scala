package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.nio.channels.{FileChannel, FileLock, OverlappingFileLockException}
import java.nio.file.Path
import java.nio.file.StandardOpenOption.{CREATE, WRITE}

import scala.annotation.tailrec
import scala.concurrent.duration.*
import scala.util.Using

/** Lets one command at a time write to a rulebook. It is the operating system's lock on a file of
  * the rulebook's folder, which ends with the process that holds it, however that ends: the file
  * itself stays and says nothing. Who writes without it, such as an editor, is not held up.
  */
private[cli] object RulebookLock:

  /** The file, which the rulebook's reader passes over. */
  val Name: String = ".lock"

  private val Between = 50.millis

  /** Runs `run` while it holds the lock of the rulebook in `folder`, which it waits for as long as
    * `patience`.
    */
  def holding[A](folder: Path, patience: FiniteDuration)(run: => A): A =
    val file = folder.resolve(Name)
    Using.resource(Undone.unless(file)(FileChannel.open(file, CREATE, WRITE))) { channel =>
      val lock = Undone.unless(file)(taken(channel, patience.fromNow))
      try run
      finally lock.release()
    }

  @tailrec private def taken(channel: FileChannel, until: Deadline): FileLock =
    val lock =
      try Option(channel.tryLock())
      // Another thread of this process has it.
      catch case _: OverlappingFileLockException => None
    lock match
      case Some(held)                => held
      case None if until.isOverdue() =>
        throw NotWritten("another command is writing to the rulebook; try again", Vector.empty)
      case None =>
        Thread.sleep(Between.toMillis)
        taken(channel, until)
