package ua.org.wikimedia.mediawiki4s.wikitext.math

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** `CompareFormulas {answers} {differences}`: compares ours with MediaWiki's answers, each a line
  * of `scripts/wikitext-truth.sh formulas`, and writes those that differ, a line of JSON for each.
  * A formula that has to wait for chemistry is counted apart.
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
        .foldLeft((all = 0, same = 0, chemistry = 0)): (counts, formula) =>
          val ours =
            if formula.isOfChemistryTag then
              SavedFormula.notice(FormulaError.Chemistry, formula.tex, formula.options.layout)
            else formula.ours
          val isSame = ours == formula.html
          val waits = !isSame && ours.contains("Failed to parse (chemistry)")
          if !isSame then
            out.write(
              ujson.write(
                ujson.Obj(
                  "id" -> formula.id,
                  "chemistry" -> waits,
                  "tex" -> formula.tex,
                  "difference" -> SavedFormula.difference(ours, formula.html)
                )
              ) + "\n"
            )
          (
            all = counts.all + 1,
            same = counts.same + (if isSame then 1 else 0),
            chemistry = counts.chemistry + (if waits then 1 else 0)
          )
    println(
      s"${differ.all} compared, ${differ.same} the same, ${differ.chemistry} wait for chemistry, " +
        s"${(System.nanoTime() - start) / 1_000_000} ms"
    ) // scalafix:ok DisableSyntax.println
