package ua.org.wikimedia.mediawiki4s.wikitext

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** `CompareTrees {truth.jsonl}`: compares the parser's trees with those that
  * `scripts/wikitext-truth.sh trees` wrote, prints how many differ and the first ten, and exits 1
  * when any does, or when the file holds no text.
  */
object CompareTrees:

  private val Shown = 10
  private val Cut = 600

  private final case class Count(texts: Int, differing: Int, first: Vector[String]):

    def add(tree: MediaWikiTrees.Case): Count =
      if !tree.differs then copy(texts = texts + 1)
      else
        val shown = if first.size < Shown then first :+ tree.shown(Cut) else first
        Count(texts + 1, differing + 1, shown)

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(file) =>
      val count = MediaWikiTrees.onBigStack(compare(Path.of(file)))
      count.first.foreach(println)
      val nothing = if count.texts == 0 then ", so nothing was compared" else ""
      println( // scalafix:ok DisableSyntax.println
        s"$file: ${count.texts} texts, ${count.differing} differ$nothing"
      )
      if count.texts == 0 || count.differing > 0 then sys.exit(1)
    case _ => sys.error("usage: CompareTrees {truth.jsonl}")

  private def compare(file: Path): Count =
    Using.resource(Files.lines(file, UTF_8)): lines =>
      lines
        .iterator()
        .asScala
        .map(MediaWikiTrees.read)
        .foldLeft(Count(0, 0, Vector.empty))(_.add(_))
