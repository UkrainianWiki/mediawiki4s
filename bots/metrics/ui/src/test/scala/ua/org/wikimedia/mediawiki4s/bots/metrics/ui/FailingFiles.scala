package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.util.concurrent.atomic.AtomicReference

import scala.annotation.targetName

/** The files of a `project`, of which a spec has some writes fail. */
private final class FailingFiles(project: ProjectFolder) extends HeldFiles:

  /** Why the write of a file is to fail; it does not without a reason. */
  private val fails: AtomicReference[String => Option[NotSaved]] = AtomicReference(_ => None)

  private def written(name: String)(write: => Either[NotSaved, Unit]) =
    fails.get()(name).fold(write)(Left(_))

  def held(name: String): HeldFile = project.held(name)
  def replaceHeld(name: String, version: String, bytes: Array[Byte]): Either[NotSaved, Unit] =
    written(name)(project.replaceHeld(name, version, bytes))
  def removeHeld(name: String, version: String): Either[NotSaved, Unit] =
    written(name)(project.removeHeld(name, version))

  /** Has the writes fail for which `which` holds, given the file and how often it was written from
    * now on.
    */
  def failing(which: (String, Int) => Boolean): Unit =
    failing((name, times) => Option.when(which(name, times))(NotSaved.NotWritten("IOException")))

  /** The same, for the reason that `which` gives. */
  @targetName("failingFor")
  def failing(which: (String, Int) => Option[NotSaved]): Unit =
    val counted = AtomicReference(Map.empty[String, Int])
    fails.set { name =>
      val before = counted.getAndUpdate(of => of.updated(name, of.getOrElse(name, 0) + 1))
      which(name, before.getOrElse(name, 0))
    }
