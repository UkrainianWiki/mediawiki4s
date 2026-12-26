package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.concurrent.{Callable, FutureTask}

/** A thread with a small stack, on which what takes a call for each level of a deep tree fails. */
object SmallStack:

  private val Size = 256L * 1024

  def apply[A](work: => A): A = sized(Size)(work)

  /** The same with a stack of `size` bytes, for work that needs more than the usual one. */
  def sized[A](size: Long)(work: => A): A =
    val task = FutureTask(
      new Callable[A]:
        def call(): A = work
    )
    Thread(null, task, "stack of its own", size).start() // scalafix:ok DisableSyntax.null
    task.get
