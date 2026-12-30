package ua.org.wikimedia.mediawiki4s.examples

import java.nio.file.Files
import java.nio.file.Path

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The living documents: every link leads to something, the files that a session loads stay short,
  * and the root's `CLAUDE.md` names the one of every folder. Reads files only.
  */
class DocumentsSpec extends AnyFlatSpec with Matchers:

  private val Instructions = Path.of("CLAUDE.md")
  private val Readme = Path.of("README.md")

  /** The largest size of a folder's `CLAUDE.md`, in bytes. */
  private val Default = 20_000

  /** The files with another limit. A limit is only ever lowered; the two folders' entries go once
    * their text is shortened.
    */
  private val Limits: Map[String, Int] = Map(
    "README.md" -> 15_000,
    "api/core/CLAUDE.md" -> 52_000,
    "bots/metrics/CLAUDE.md" -> 30_000
  )

  private lazy val instructions: Vector[Path] =
    Documents.markdown.filter(_.getFileName == Instructions)

  "links" should "leave out code, and addresses with a scheme" in {
    val text = "[a](x.md#one) `[b](y.md)` [c](https://example.org) [d](#two)\n```\n[e](z.md)\n```\n"
    Documents.links(text) shouldBe Vector("x.md#one", "#two")
  }

  "anchors" should "be GitHub's" in {
    Documents.anchors("# A b\n## `mwx`, the command line\n## A b\n```\n# no\n```\n") shouldBe
      Set("a-b", "mwx-the-command-line", "a-b-1")
  }

  it should "be the ids of a page's own anchors too" in {
    Documents.anchors("<a id=\"here\"></a>\n") shouldBe Set("here")
  }

  "mapped" should "be the CLAUDE.md files that the rows of a table link" in {
    val text = "[z](dumps/CLAUDE.md)\n| `a` | [x](api/core/CLAUDE.md) | [y](api/README.md) |\n"
    Documents.mapped(text) shouldBe Set(Path.of("api/core/CLAUDE.md"))
  }

  "a link to the page that it stands on" should "need a heading" in {
    Documents.leads(Readme, "README.md") shouldBe false
    Documents.leads(Readme, "#install") shouldBe true
  }

  "every link of the living documents" should "lead to something" in {
    val broken =
      for
        file <- Documents.markdown
        target <- Documents.links(Files.readString(file))
        if !Documents.leads(file, target)
      yield s"$file: $target"
    broken shouldBe empty
  }

  "CLAUDE.md" should "stay short, and so should README.md and the folders' own" in {
    val long =
      for
        file <- Readme +: instructions
        size = Files.size(file)
        limit = Limits.getOrElse(file.toString, Default)
        if size > limit
      yield s"$file has $size bytes, more than $limit: move or shorten, and never raise a limit"
    long shouldBe empty
  }

  it should "name every folder's CLAUDE.md, and only those that are there" in {
    Documents.mapped(Files.readString(Instructions)) shouldBe
      instructions.filterNot(_ == Instructions).toSet
  }
