package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

/** Compares our expansions with those that `scripts/wikitext-truth.sh expand` has written:
  * `{answers} {differences}`. Tells how many differ and writes them to the second file.
  */
object CompareExpansions:

  def main(args: Array[String]): Unit =
    val answers = Answers.read(Files.readAllLines(Path.of(args(0))).asScala.iterator)
    val compared = answers.pages.map(Compared.of(_, answers))
    val (waiting, whole) = compared.partition(_.waits)
    val differences = whole.flatMap(_.difference)
    val counts = s"${whole.size} compared, ${waiting.size} wait, ${differences.size} differ"
    Files.writeString(
      Path.of(args(1)),
      ((counts +: differences) ++ waiting.map(page => s"waits: ${page.answer.page.text}"))
        .mkString("\n\n")
    )
    println(counts) // scalafix:ok DisableSyntax.println
