package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.IdentityHashMap

import scala.collection.mutable

/** What is known of objects, by the objects themselves: two may be equal. What came last can be
  * forgotten, so that nothing holds the objects of a call that was given up.
  */
private[wikitext] final class ByIdentity[V]:

  private val values = IdentityHashMap[AnyRef, V]
  private val keys = mutable.ArrayBuffer.empty[AnyRef]

  def size: Int = keys.size

  def get(key: AnyRef): Option[V] = Option(values.get(key))

  def put(key: AnyRef, value: V): Unit =
    if !values.containsKey(key) then keys += key
    values.put(key, value): Unit

  /** Forgets all but the first `count` objects. */
  def cutTo(count: Int): Unit =
    keys.iterator.drop(count).foreach(values.remove)
    keys.takeInPlace(count): Unit
