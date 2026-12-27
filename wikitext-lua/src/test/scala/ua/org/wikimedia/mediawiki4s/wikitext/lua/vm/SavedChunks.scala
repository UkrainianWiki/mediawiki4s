package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Using

/** A chunk of Lua with what MediaWiki's Lua gave for it. */
private[vm] final case class SavedChunk(id: String, lua: String, answer: SavedChunk.Answer)

private[vm] object SavedChunk:

  /** Values as `{type}:{text}`. */
  enum Answer:
    case Results(values: Vector[String])
    case Error(value: String)

    /** Neither results nor an error that a program can catch. */
    case Stopped(why: String)

  def read(line: String): SavedChunk =
    val fields = ujson.read(line).obj
    val answer = fields
      .get("results")
      .map(values => Answer.Results(values.arr.map(_.str).toVector))
      .orElse(fields.get("error").map(value => Answer.Error(value.str)))
      .getOrElse(Answer.Stopped(fields("stopped").str))
    SavedChunk(fields("id").str, fields("lua").str, answer)

/** The chunks that `scripts/lua-truth.sh save` writes: those of `cases.jsonl` and then random ones.
  */
private[vm] object SavedChunks:

  /** Those that `RandomLua(Seed)` makes. */
  val Seed = 20261227L
  val Random = 1000

  val all: Vector[SavedChunk] = lines("lua-5.1.jsonl").map(SavedChunk.read)
  val random: Vector[SavedChunk] = all.takeRight(Random)

  /** The results of the chunk of `cases.jsonl` named `id`. */
  def results(id: String): Vector[String] =
    all.find(_.id == id).map(_.answer) match
      case Some(SavedChunk.Answer.Results(values)) => values
      case other                                   => sys.error(s"$id: $other")

  def lines(name: String): Vector[String] =
    Using.resource(getClass.getResourceAsStream(s"/lua/$name"))(in =>
      String(in.readAllBytes, UTF_8).linesIterator.toVector
    )
