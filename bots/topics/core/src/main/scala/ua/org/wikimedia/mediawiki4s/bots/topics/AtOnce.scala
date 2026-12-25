package ua.org.wikimedia.mediawiki4s.bots.topics

import java.util.concurrent.{Callable, Executors}

import scala.jdk.CollectionConverters.*
import scala.util.Using

private[topics] object AtOnce:

  /** `run` of every item, as many at a time as there are processors, in the items' order. */
  def apply[A, B](items: Vector[A])(run: A => B): Vector[B] =
    val tasks = items.map[Callable[B]](item => () => run(item))
    Using.resource(Executors.newFixedThreadPool(Runtime.getRuntime.availableProcessors)) { pool =>
      pool.invokeAll(tasks.asJava).asScala.map(_.get).toVector
    }
