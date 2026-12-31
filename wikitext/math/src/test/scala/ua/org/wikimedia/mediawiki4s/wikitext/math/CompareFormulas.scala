package ua.org.wikimedia.mediawiki4s.wikitext.math

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** `CompareFormulas {answers} {differences}`: compares ours with MediaWiki's answers, each a line
  * of `scripts/wikitext-truth.sh formulas`, and writes those that differ, a line of JSON for each.
  * Formulas with chemistry are also counted apart.
  */
object CompareFormulas:

  def main(args: Array[String]): Unit =
    val start = System.nanoTime()
    val differ = Using.resources(
      Files.newBufferedReader(Path.of(args(0))),
      Files.newBufferedWriter(Path.of(args(1)))
    ): (in, out) =>
      in.lines()
        .iterator()
        .asScala
        .map(line => SavedFormula.of(ujson.read(line)))
        .foldLeft((all = 0, same = 0, chemistry = 0, sameChemistry = 0)): (counts, formula) =>
          val ours = formula.ours
          val isSame = ours == formula.html
          val isChemistry = OfChemistry.findFirstIn(formula.whole).nonEmpty
          if !isSame then
            out.write(
              ujson.write(
                ujson.Obj(
                  "id" -> formula.id,
                  "chemistry" -> isChemistry,
                  "tex" -> formula.tex,
                  "difference" -> SavedFormula.difference(ours, formula.html)
                )
              ) + "\n"
            )
          (
            all = counts.all + 1,
            same = counts.same + one(isSame),
            chemistry = counts.chemistry + one(isChemistry),
            sameChemistry = counts.sameChemistry + one(isChemistry && isSame)
          )
    println(
      s"${differ.all} compared, ${differ.same} the same; ${differ.chemistry} with chemistry, " +
        s"${differ.sameChemistry} of them the same; " +
        s"${(System.nanoTime() - start) / 1_000_000} ms"
    ) // scalafix:ok DisableSyntax.println

  private def one(is: Boolean): Int = if is then 1 else 0

  private val OfChemistry = "\\\\(?:ce|pu)(?![a-zA-Z])".r
