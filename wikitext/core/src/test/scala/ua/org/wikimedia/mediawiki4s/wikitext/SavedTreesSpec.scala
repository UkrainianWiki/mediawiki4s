package ua.org.wikimedia.mediawiki4s.wikitext

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** The trees of MediaWiki that `scripts/wikitext-truth.sh` wrote with `save` and
  * `save-transcluded`, so that every build compares the parser with MediaWiki, without Docker. The
  * files are never written by hand.
  */
class SavedTreesSpec extends AnyFlatSpec with Matchers:

  private val Shown = 5
  private val Cut = 2_000

  private final class Saved(file: String):

    lazy val bytes: Array[Byte] =
      Using.resource(Option(getClass.getResourceAsStream(file)).getOrElse(fail(s"no $file")))(
        _.readAllBytes()
      )

    private lazy val lines = String(bytes, UTF_8).split('\n').toVector

    lazy val header: ujson.Value = ujson.read(lines.head)

    lazy val trees: Vector[MediaWikiTrees.Case] = lines.drop(1).map(MediaWikiTrees.read)

  private val viewed = Saved("/trees/mediawiki-1.47.jsonl")
  private val transcluded = Saved("/trees/mediawiki-1.47-transcluded.jsonl")

  private def checkSize(saved: Saved, leastTrees: Int, mostBytes: Int): Unit =
    saved.header("mediawiki").str should startWith("1.47.")
    saved.header("seed").num should be >= 0.0
    saved.trees.size should be >= leastTrees
    saved.bytes.length should be <= mostBytes: Unit

  private def checkTrees(saved: Saved): Unit =
    val differing = saved.trees.filter(_.differs)
    withClue(differing.take(Shown).map(_.shown(Cut)).mkString("\n", "\n", "\n")):
      differing.size shouldBe 0: Unit

  behavior of "the saved trees"

  it should "tell the MediaWiki that gave them and the seed, and stay small" in {
    checkSize(viewed, leastTrees = 3_000, mostBytes = 2_000_000)
    checkSize(transcluded, leastTrees = 900, mostBytes = 1_000_000)
  }

  it should "be what the parser reads in every one of the texts" in checkTrees(viewed)

  it should "be what it reads in every text that is transcluded, many with a part left out" in {
    transcluded.trees.map(_.reading).toSet shouldBe Set(Reading.Transcluded)
    transcluded.trees.count(tree => ujson.write(tree.tree).contains("[\"ignore\"")) should be >= 300
    checkTrees(transcluded)
  }

  it should "come from a wiki with the tags of WikiSyntax.wikimedia" in {
    val php = Files.readString(Path.of("docker/wikitext/Truth.php"))
    val list = php.split("const TAGS = \\[", 2)(1).takeWhile(_ != ']')
    val tags = "'([^']+)'".r.findAllMatchIn(list).map(_.group(1)).toSet
    tags shouldBe WikiSyntax.wikimedia(TitleCodec(Vector.empty)).words.extensionTags
  }
