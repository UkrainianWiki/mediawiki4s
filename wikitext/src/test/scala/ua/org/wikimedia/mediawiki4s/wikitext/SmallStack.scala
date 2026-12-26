package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.concurrent.{Callable, FutureTask}

/** A thread with a small stack, on which what takes a call for each level of a deep tree fails. */
object SmallStack:

  private val Size = 256L * 1024

  def apply[A](work: => A): A =
    val task = FutureTask(
      new Callable[A]:
        def call(): A = work
    )
    Thread(null, task, "small stack", Size).start() // scalafix:ok DisableSyntax.null
    task.get
