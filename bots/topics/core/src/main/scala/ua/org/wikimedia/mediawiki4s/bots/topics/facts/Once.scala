package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import scala.jdk.CollectionConverters.*

/** A value for each key, made when first asked for and kept. Several threads may ask at once: one
  * makes the value, and the others that want the same key wait for it, so it is never made twice at
  * the same time. A making that fails keeps nothing: whoever asks next makes it again.
  */
private[topics] final class Once[K, V]:

  private final class Slot:
    val lock: ReentrantLock = ReentrantLock()
    val value: AtomicReference[Option[V]] = AtomicReference(Option.empty[V])

  private val slots = ConcurrentHashMap[K, Slot]()

  /** The value of `key`, which `make` gives when there is none yet. A thread that waits for another
    * to make it may be interrupted.
    */
  def apply(key: K)(make: => V): V =
    val slot = slots.computeIfAbsent(key, _ => Slot())
    slot.value.get.getOrElse {
      slot.lock.lockInterruptibly()
      try
        slot.value.get.getOrElse {
          val made = make
          slot.value.set(Some(made))
          made
        }
      finally slot.lock.unlock()
    }

  /** How many values are kept. */
  def size: Int = slots.values.asScala.count(_.value.get.isDefined)
