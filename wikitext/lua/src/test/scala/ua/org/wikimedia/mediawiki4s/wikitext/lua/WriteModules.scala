package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Random

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers

/** `WriteModules {seed} {count} {file}`: writes pages, each with a module of 50 random calls of
  * `mw.ustring`, which `scripts/wikitext-truth.sh expand` reads.
  */
object WriteModules:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(seed, count, file) =>
      val calls = RandomUstring(Random(seed.toLong))
      val pages = Vector.tabulate(count.toInt): number =>
        ujson.write(
          ujson.Obj(
            "id" -> s"random-${number + 1}",
            "title" -> "Сторінка",
            "text" -> "{{#invoke:M|f}}",
            "pages" -> ujson.Obj("Модуль:M" -> calls.next())
          )
        )
      Files.write(Path.of(file), pages.asJava): Unit
    case _ => sys.error("usage: WriteModules {seed} {count} {file}")

/** `CompareModules {file} {differences}`: runs the modules of that script's answers here. */
object CompareModules:

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(file, differences) =>
      val saved = Answers.read(Files.readAllLines(Path.of(file)).asScala.iterator)
      val different = saved.pages.flatMap(SavedModules.difference(_, saved))
      Files.write(Path.of(differences), different.asJava): Unit
      Console.out.println( // scalafix:ok DisableSyntax.println
        s"${saved.pages.size} compared, ${different.size} differ"
      )
      if different.nonEmpty then sys.exit(1)
    case _ => sys.error("usage: CompareModules {file} {differences}")
