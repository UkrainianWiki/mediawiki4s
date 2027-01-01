package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.lang.management.ManagementFactory

import scala.concurrent.{Await, Promise}
import scala.concurrent.duration.*

import org.scalatest.Assertions.fail

/** Runs what might never end on a thread of its own, since an expansion cannot be interrupted. */
object Soon:

  /** A thread's usual stack. */
  private val Stack = 1L << 20

  /** Beyond it the work is taken for endless, also on a computer with much else to do. */
  val Patience: FiniteDuration = 90.seconds

  /** What `body` gives, when it takes no more than `most` of the processor's time. */
  def within[A](most: FiniteDuration)(body: => A): A =
    val done = Promise[(A, FiniteDuration)]()
    val run: Runnable = () =>
      try
        val result = body
        done.success(
          (result, ManagementFactory.getThreadMXBean.getCurrentThreadCpuTime.nanos)
        ): Unit
      // Any error, also one that `Try` lets through: nobody would wait for the end else.
      catch case error: Throwable => done.failure(error): Unit
    val thread = Thread(Thread.currentThread.getThreadGroup, run, "expansion", Stack)
    thread.setDaemon(true)
    thread.start()
    val (result, taken) = Await.result(done.future, Patience)
    if taken > most then fail(s"took ${taken.toMillis} ms of the processor's time")
    result
