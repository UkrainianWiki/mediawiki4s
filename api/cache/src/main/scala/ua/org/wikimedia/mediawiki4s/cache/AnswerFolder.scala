package ua.org.wikimedia.mediawiki4s.cache

import java.io.{DataInputStream, DataOutputStream}
import java.nio.file.{Files, Path}
import java.time.Instant

import scala.concurrent.duration.{Duration, FiniteDuration}
import scala.jdk.DurationConverters.*
import scala.util.control.NonFatal

import sttp.client4.caching.Cache
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime.identityRuntime
import ua.org.wikimedia.mediawiki4s.api.Pipeline

/** The answers in `folder`, a file each: when it was asked for, then its body. Its name is the
  * SHA-256 of the request and of the number of the stored form, so it shows nothing of either.
  */
private[cache] final class AnswerFolder(
    folder: Path,
    maxAge: Option[FiniteDuration],
    now: () => Instant
) extends Cache[Identity]:
  import AnswerFolder.*

  /** When this thread last asked for what is not kept: its answer is at least as new. */
  private val askedAt = ThreadLocal.withInitial[Option[Instant]](() => None)

  /** The oldest answer given to this thread in the [[timed]] read that runs. */
  private val oldest = ThreadLocal.withInitial[Option[Instant]](() => None)

  def get(key: Array[Byte]): Option[Array[Byte]] =
    val time = now()
    val kept = KeptFile.read(pathOf(key)) { file =>
      val in = DataInputStream(file)
      Instant.ofEpochMilli(in.readLong()) -> in.readAllBytes()
    }
    val usable = kept.collect { case (at, body) if isFresh(at, time) => at -> body }
    usable match
      case Some((at, _)) => oldest.set((oldest.get.toVector :+ at).minOption)
      case None          => askedAt.set(Some(time))
    usable.map((_, body) => body)

  private def isFresh(at: Instant, time: Instant): Boolean =
    maxAge.forall(age => !at.isAfter(time) && time.isBefore(at.plus(age.toJava)))

  /** Its age is told by [[isFresh]], not by `ttl`. */
  def set(key: Array[Byte], value: Array[Byte], ttl: FiniteDuration): Unit =
    if AnswerRules.isWhole(value) then keep(key, value)

  private def keep(key: Array[Byte], value: Array[Byte]): Unit =
    val at = askedAt.get.getOrElse(now())
    try
      KeptFile.write(pathOf(key)) { file =>
        val out = DataOutputStream(file)
        out.writeLong(at.toEpochMilli)
        out.write(value)
        out.flush()
      }
    catch case NonFatal(e) if !Pipeline.cancelled(identityRuntime, e) => ()

  def delete(key: Array[Byte]): Unit = Files.deleteIfExists(pathOf(key)): Unit

  def close(): Unit = ()

  def timed[A](read: => A): (A, Option[Instant]) =
    val before = oldest.get
    oldest.set(None)
    try
      val answer = read
      answer -> oldest.get
    finally oldest.set((before.toVector ++ oldest.get).minOption)

  def untimed[A](read: => A): A =
    val before = oldest.get
    try read
    finally oldest.set(before)

  private def pathOf(key: Array[Byte]): Path =
    folder.resolve(s"${KeptFile.digest(Format +: key)}$Extension")

private[cache] object AnswerFolder:

  /** The number of the stored form; a change of the form takes a new one. */
  private val Format: Byte = 1

  private val Extension = ".answer.gz"

  /** What sttp is told of how long an answer is kept. */
  val Unused: FiniteDuration = Duration.Zero
