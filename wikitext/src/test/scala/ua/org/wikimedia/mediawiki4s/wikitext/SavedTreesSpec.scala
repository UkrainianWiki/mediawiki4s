package ua.org.wikimedia.mediawiki4s.wikitext

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** The trees of MediaWiki that `scripts/wikitext-truth.sh save` wrote, so that every build compares
  * the parser with MediaWiki, without Docker. The file is never written by hand.
  */
class SavedTreesSpec extends AnyFlatSpec with Matchers:

  private val File = "/trees/mediawiki-1.47.jsonl"
  private val MostBytes = 2_000_000
  private val Shown = 5
  private val Cut = 2_000

  private lazy val bytes: Array[Byte] =
    Using.resource(Option(getClass.getResourceAsStream(File)).getOrElse(fail(s"no $File")))(
      _.readAllBytes()
    )

  private lazy val lines = String(bytes, UTF_8).split('\n').toVector

  private lazy val trees = lines.drop(1).map(MediaWikiTrees.read)

  behavior of "the saved trees"

  it should "tell the MediaWiki that gave them and the seed, and stay small" in {
    val header = ujson.read(lines.head)
    header("mediawiki").str should startWith("1.47.")
    header("seed").num should be >= 0.0
    trees.size should be >= 3_000
    bytes.length should be <= MostBytes
  }

  it should "be what the parser reads in every one of the texts" in {
    val differing = trees.filter(_.differs)
    withClue(differing.take(Shown).map(_.shown(Cut)).mkString("\n", "\n", "\n")):
      differing.size shouldBe 0
  }

  it should "come from a wiki with the tags of WikiSyntax.wikimedia" in {
    val php = Files.readString(Path.of("docker/wikitext/Truth.php"))
    val list = php.split("const TAGS = \\[", 2)(1).takeWhile(_ != ']')
    val tags = "'([^']+)'".r.findAllMatchIn(list).map(_.group(1)).toSet
    tags shouldBe WikiSyntax.wikimedia(TitleCodec(Vector.empty)).words.extensionTags
  }
