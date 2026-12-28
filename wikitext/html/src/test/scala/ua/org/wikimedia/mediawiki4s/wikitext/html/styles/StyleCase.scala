package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import java.nio.file.{Files, Path}

import scala.io.Source
import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.html.StyleRules

/** A style sheet, and what MediaWiki makes of it (`scripts/wikitext-truth.sh css`). */
final case class StyleCase(id: String, css: String, isWikimedia: Boolean, theirs: FilteredStyle):

  /** Why ours is otherwise, `None` when it is the same. */
  def difference: Option[String] =
    val rules = if isWikimedia then StyleRules.Wikimedia else StyleRules.Default
    val ours = StyleSheetFilter(rules).filtered(css, None)
    Option.unless(ours == theirs)(
      s"$id\n     css $css\n  theirs ${theirs.css}\n    ours ${ours.css}\n" +
        s"  only theirs ${theirs.errors.diff(ours.errors)}\n  only ours ${ours.errors.diff(theirs.errors)}"
    )

object StyleCase:

  def saved: Vector[StyleCase] =
    Using.resource(Source.fromResource("styles/css.jsonl", getClass.getClassLoader))(
      _.getLines().map(of).toVector
    )

  def of(line: String): StyleCase =
    val json = ujson.read(line)
    val errors = json("errors").arr.map: one =>
      StyleError(one(0).str, one.arr.drop(1).map(text).toVector)
    StyleCase(
      json("id").str,
      json("css").str,
      json.obj.get("wikimedia").exists(_.bool),
      FilteredStyle(json("filtered").strOpt, errors.toVector)
    )

  private def text(value: ujson.Value): String = value match
    case ujson.Num(number) => s"${number.toLong}"
    case other             => other.str

/** `WriteStyles {seed} {count} {out.jsonl}` writes `count` random style sheets to be given to
  * MediaWiki.
  */
object WriteStyles:
  def main(args: Array[String]): Unit =
    val seed = args(0)
    val count = args(1)
    val out = args(2)
    val random = RandomStyles(seed.toLong)
    val groups = CssGrammar.propertyNames.grouped(8).toVector
    val lines = Vector.tabulate(count.toInt): n =>
      val css =
        if n % 4 == 3 then random.sheet(broken = 20)
        else random.declarations(groups((n - n / 4) % groups.length), broken = 40)
      ujson.write(ujson.Obj("id" -> s"r$seed-$n", "css" -> css, "wikimedia" -> (n % 2 == 0)))
    Files.write(Path.of(out), lines.asJava)

/** `CompareStyles {answers.jsonl} {differences.txt}` compares ours with MediaWiki's answers. */
object CompareStyles:
  def main(args: Array[String]): Unit =
    val answers = args(0)
    val out = args(1)
    val cases = Files.readAllLines(Path.of(answers)).asScala.toVector.map(StyleCase.of)
    val found = cases.flatMap(_.difference)
    Files.write(Path.of(out), found.asJava)
    println(
      s"${cases.length} compared, ${found.length} differ"
    ) // scalafix:ok DisableSyntax.println
