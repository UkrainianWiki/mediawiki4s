package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Random

/** `WriteLua {seed} {count} {file}`: writes random chunks, which `scripts/lua-truth.sh run` reads.
  */
object WriteLua:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(seed, count, file) =>
      val chunks = RandomLua(Random(seed.toLong))
      val lines = Vector.tabulate(count.toInt)(n =>
        ujson.write(ujson.Obj("id" -> s"random ${n + 1}", "lua" -> chunks.next().lua))
      )
      Files.write(Path.of(file), lines.asJava): Unit
    case _ => sys.error("usage: WriteLua {seed} {count} {file}")

/** `CompareLua {seed} {file} {differences}`: compares the classes with the answers of
  * `scripts/lua-truth.sh run` to the chunks that `WriteLua` made of the same seed.
  */
object CompareLua:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(seed, file, differences) =>
      val chunks = RandomLua(Random(seed.toLong))
      val saved = Files.readAllLines(Path.of(file)).asScala.toVector.map(SavedChunk.read)
      val different = saved.flatMap(chunk => difference(chunks.next(), chunk))
      Files.write(Path.of(differences), different.asJava): Unit
      Console.out.println(
        s"${saved.size} compared, ${different.size} differ"
      ) // scalafix:ok DisableSyntax.println
      if different.nonEmpty then sys.exit(1)
    case _ => sys.error("usage: CompareLua {seed} {file} {differences}")

  private[vm] def difference(chunk: RandomChunk, saved: SavedChunk): Option[String] =
    require(chunk.lua == saved.lua, s"${saved.id} is of another seed")
    val ours = SavedChunk.Answer.Results(chunk.ours())
    Option.when(ours != saved.answer)(s"${saved.lua}\n  ours: $ours\n  Lua's: ${saved.answer}")

/** `WritePrograms {seed} {count} {file}`: random programs, for the same script. */
object WritePrograms:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(seed, count, file) =>
      val programs = RandomPrograms(Random(seed.toLong))
      val lines = Vector.tabulate(count.toInt)(n =>
        ujson.write(ujson.Obj("id" -> s"program ${n + 1}", "lua" -> programs.next()))
      )
      Files.write(Path.of(file), lines.asJava): Unit
    case _ => sys.error("usage: WritePrograms {seed} {count} {file}")

/** `ComparePrograms {file} {differences}`: runs the chunks of the script's answers. */
object ComparePrograms:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(file, differences) =>
      val saved = Files.readAllLines(Path.of(file)).asScala.toVector.map(SavedChunk.read)
      val different = saved.flatMap: chunk =>
        val ours = RunLua(chunk.lua)
        Option.when(ours != chunk.answer)(
          s"---- ${chunk.id}\n${chunk.lua}\n  ours: $ours\n  Lua's: ${chunk.answer}"
        )
      Files.write(Path.of(differences), different.asJava): Unit
      Console.out.println( // scalafix:ok DisableSyntax.println
        s"${saved.size} compared, ${different.size} differ"
      )
      if different.nonEmpty then sys.exit(1)
    case _ => sys.error("usage: ComparePrograms {file} {differences}")

/** `WriteCalls {seed} {count} {file}`: `count` programs of ten calls, for the same script. */
object WriteCalls:
  private val Calls = 10

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(seed, count, file) =>
      val calls = RandomCalls(Random(seed.toLong))
      val lines = Vector.tabulate(count.toInt)(n =>
        ujson.write(ujson.Obj("id" -> s"calls ${n + 1}", "lua" -> calls.next(Calls)))
      )
      Files.write(Path.of(file), lines.asJava): Unit
    case _ => sys.error("usage: WriteCalls {seed} {count} {file}")
