package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.nio.charset.StandardCharsets.UTF_8

import scala.io.Source
import scala.util.Using

/** Where an answer is not MediaWiki's for good: the case, the part of the answer and the reason. */
final case class Differs(id: String, part: String, reason: String)

object Differs:

  lazy val all: Vector[Differs] =
    Using.resource(getClass.getResourceAsStream("/api/differs.tsv")): in =>
      Source
        .fromInputStream(in, UTF_8.name)
        .getLines()
        .filterNot(line => line.isBlank || line.startsWith("#"))
        .map(_.split("\t") match
          case Array(id, part, reason) => Differs(id, part, reason)
          case other                   =>
            throw IllegalArgumentException(other.mkString("a line of differs.tsv: ", "|", "")))
        .toVector

  /** The parts of the two answers that are not the same: `parse.text`, or `warnings` for a key that
    * holds no others.
    */
  def between(theirs: ujson.Value, ours: ujson.Value): Vector[String] =
    val (left, right) = (partsOf(theirs), partsOf(ours))
    (left.keySet ++ right.keySet).toVector.sorted.filter(key => left.get(key) != right.get(key))

  private def partsOf(answer: ujson.Value): Map[String, ujson.Value] =
    answer.obj.toMap.flatMap: (key, value) =>
      value.objOpt.filter(_.nonEmpty) match
        case None         => Map(key -> value)
        case Some(fields) => fields.map((name, inner) => s"$key.$name" -> inner).toMap
