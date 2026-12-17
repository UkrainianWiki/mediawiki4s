package ua.org.wikimedia.mediawiki4s.oracle

import scala.annotation.tailrec

/** A path to a key; the segment "[]" stands for every element of an array, and "{}" for every value
  * of an object whose keys are data (a map: the namespaces by id, the rate limits by action).
  */
final case class KeyPath(segments: Vector[String]):

  /** The path as text: `query.pages[].revisions[].user`. */
  def show: String =
    segments.foldLeft("")((text, segment) =>
      if KeyPath.Wildcards(segment) then text + segment
      else if text.isEmpty then segment
      else s"$text.$segment"
    )

  def /(key: String): KeyPath = KeyPath(segments :+ key)

  def elements: KeyPath = this / KeyPath.Elements

  def isPrefixOf(other: KeyPath): Boolean = other.segments.startsWith(segments)

object KeyPath:

  val Elements: String = "[]"

  /** Every value of a map. */
  val Values: String = "{}"

  /** The segments that stand for every element or value rather than one key. */
  val Wildcards: Set[String] = Set(Elements, Values)

  val Root: KeyPath = KeyPath(Vector.empty)

  def parse(text: String): KeyPath =
    if text.isEmpty then Root
    else KeyPath(text.split('.').toVector.flatMap(part => split(part, Vector.empty)))

  /** Strips the trailing "[]" and "{}" segments of part one at a time. */
  @tailrec
  private def split(part: String, wildcards: Vector[String]): Vector[String] =
    Wildcards.find(part.endsWith) match
      case Some(wildcard) => split(part.stripSuffix(wildcard), wildcard +: wildcards)
      case None           => (if part.isEmpty then Vector.empty else Vector(part)) ++ wildcards

  /** The path with each key of a map (an object at one of `maps`, themselves written with "{}")
    * written as "{}".
    */
  def generalise(path: KeyPath, maps: Set[KeyPath]): KeyPath =
    path.segments.foldLeft(Root) { (at, segment) =>
      if segment != Elements && maps(at) then at / Values else at / segment
    }

  /** Every key path under value, arrays as "[]". */
  def of(value: ujson.Value): Set[KeyPath] = under(value, Root)

  private def under(value: ujson.Value, at: KeyPath): Set[KeyPath] = value match
    case ujson.Obj(fields) =>
      fields.iterator.flatMap { (key, child) =>
        val path = at / key
        under(child, path) + path
      }.toSet
    case ujson.Arr(items) =>
      val path = at.elements
      items.iterator.flatMap(under(_, path)).toSet ++ (if items.isEmpty then Set.empty
                                                       else Set(path))
    case _ => Set.empty

  /** The values at every match of path. */
  def at(value: ujson.Value, path: KeyPath): Vector[ujson.Value] =
    path.segments.foldLeft(Vector(value)) { (current, segment) =>
      current.flatMap {
        case ujson.Arr(items) if segment == Elements  => items.toVector
        case ujson.Obj(fields) if segment == Values   => fields.values.toVector
        case ujson.Obj(fields) if segment != Elements => fields.get(segment).toVector
        case _                                        => Vector.empty
      }
    }

enum JsonType:
  case Null, Bool, Integer, Number, Text, List, Object

object JsonType:

  def of(value: ujson.Value): JsonType = value match
    case ujson.Null               => Null
    case ujson.True | ujson.False => Bool
    case ujson.Num(number)        =>
      if !number.isInfinite && number == Math.rint(number) then Integer else Number
    case ujson.Str(_) => Text
    case ujson.Arr(_) => List
    case ujson.Obj(_) => Object
