package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.{IOException, RandomAccessFile}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.concurrent.{ExecutionException, FutureTask, TimeUnit, TimeoutException}

import scala.util.Using

import org.scalatest.Assertions

/** Inputs given as a named pipe, which holds its text for one read only. Opening a pipe waits for
  * its other side, so all that may open one runs on a thread of its own with a time limit, after
  * which the pipe is opened here and what waits for it ends.
  */
trait NamedPipes extends Assertions:

  private val LimitSeconds = 30L
  private val ReleaseTries = 100
  private val ReleaseMillis = 50L

  /** Makes a named pipe at `path`; the test is cancelled where there are none. */
  def pipe(path: Path): Path =
    val made =
      try ProcessBuilder("mkfifo", path.toString).start().waitFor() == 0
      catch case _: IOException => false
    assume(made, "no named pipe can be made here")
    path

  /** What `use` gives, which must not open the pipe. */
  def unopened[A](pipe: Path)(use: => A): A =
    val reading = Task(use)
    try reading.result("the pipe was opened")
    finally release(pipe, Vector(reading.thread))

  /** What `use` gives, which opens the pipe and reads `text` from it. `opened` runs when the pipe
    * was opened, before it holds anything.
    */
  def feeding[A](pipe: Path, text: String)(opened: => Unit)(use: => A): A =
    val writing = Task(Using.resource(Files.newOutputStream(pipe)) { out =>
      opened
      out.write(text.getBytes(UTF_8))
    })
    val reading = Task(use)
    try
      val got = reading.result("the pipe was read more than once")
      writing.result("the pipe was not opened")
      got
    finally release(pipe, Vector(reading.thread, writing.thread))

  private final class Task[A](use: => A):
    private val task = FutureTask[A](() => use)
    val thread: Thread = Thread(task, "named-pipe")
    thread.setDaemon(true)
    thread.start()

    def result(otherwise: String): A =
      try task.get(LimitSeconds, TimeUnit.SECONDS)
      catch
        case _: TimeoutException   => fail(otherwise)
        case e: ExecutionException => throw e.getCause

  /** Opens both sides, which never waits, until no thread waits for one. */
  private def release(pipe: Path, threads: Vector[Thread]): Unit =
    for _ <- 1 to ReleaseTries; thread <- threads if thread.isAlive do
      RandomAccessFile(pipe.toFile, "rw").close()
      thread.join(ReleaseMillis)
