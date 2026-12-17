package ua.org.wikimedia.mediawiki4s.oracle

import java.util.LinkedHashMap as JavaMap

import scala.collection.mutable
import scala.util.control.NonFatal

import upickle.core.LinkedHashMap

/** The keys a decoder looks up in an answer, found or not: goal 3's evidence for a key the decoder
  * asks for that no answer held (a misspelt key, or one an upgrade renamed), which altering the
  * answer cannot show, since only the keys an answer holds are altered.
  *
  * The answer is copied with every object over a map that records each `get` with its path (every
  * array's elements as "[]"); `ujson.Obj` keeps its keys in upickle's `LinkedHashMap`, whose `get`,
  * `contains` and `apply` all go through the `get` of the Java map it wraps, which the copy
  * overrides. Its constructor is private, so the copy builds it by reflection. A decoder that reads
  * an object by walking its entries (upickle's readers of a model) looks nothing up: it gives no
  * lookups, and goal 3 falls back to the deepest path it reads.
  */
object Lookups:

  /** The paths the decoder looked up in `body`; none when it fails. */
  def of(decode: ujson.Value => Any, body: ujson.Value): Set[KeyPath] =
    val seen = mutable.Set.empty[KeyPath]
    try
      decode(recording(body, KeyPath.Root, seen))
      seen.toSet
    catch case NonFatal(_) => Set.empty

  private val wrap = classOf[LinkedHashMap[?, ?]].getDeclaredConstructor(classOf[JavaMap[?, ?]])
  wrap.setAccessible(true)

  /** A Java map that records the path of every key it is asked for. */
  private final class Recording(at: KeyPath, seen: mutable.Set[KeyPath])
      extends JavaMap[String, ujson.Value]:
    override def get(key: Object): ujson.Value =
      key match
        case name: String => seen += at / name
        case _            => ()
      super.get(key)

  private def recording(
      value: ujson.Value,
      at: KeyPath,
      seen: mutable.Set[KeyPath]
  ): ujson.Value = value match
    case ujson.Obj(fields) =>
      val map = Recording(at, seen)
      fields.foreach((key, child) => map.put(key, recording(child, at / key, seen)))
      ujson.Obj(wrap.newInstance(map).asInstanceOf[LinkedHashMap[String, ujson.Value]])
    case ujson.Arr(items) => ujson.Arr.from(items.map(recording(_, at.elements, seen)))
    case other            => other
