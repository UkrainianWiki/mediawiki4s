package ua.org.wikimedia.mediawiki4s.bots.topics

import java.util.concurrent.{Callable, ExecutionException, Executors}

import scala.jdk.CollectionConverters.*
import scala.util.Using

private[topics] object AtOnce:

  /** `run` of every item, as many at a time as there are processors, in the items' order. When one
    * fails, its own failure is thrown.
    */
  def apply[A, B](items: Vector[A])(run: A => B): Vector[B] =
    val tasks = items.map[Callable[B]](item => () => run(item))
    Using.resource(Executors.newFixedThreadPool(Runtime.getRuntime.availableProcessors)) { pool =>
      try pool.invokeAll(tasks.asJava).asScala.map(_.get).toVector
      catch case wrapped: ExecutionException => throw wrapped.getCause
    }
