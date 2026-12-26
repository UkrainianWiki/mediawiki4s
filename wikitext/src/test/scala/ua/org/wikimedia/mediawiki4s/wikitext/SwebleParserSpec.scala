package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.concurrent.Executors

import scala.concurrent.duration.*
import scala.concurrent.{Await, ExecutionContext, Future}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.sweble.wikitext.engine.EngineException
import org.sweble.wikitext.parser.nodes.{WtInternalLink, WtNode, WtTemplate}
import org.sweble.wikitext.parser.parser.LinkTargetException

class SwebleParserSpec extends AnyFlatSpec with Matchers:

  import TemplateParser.*

  private val target: PartialFunction[WtNode, String] = { case link: WtInternalLink =>
    getText(link.getTarget)
  }

  "SwebleParser" should "give the first node and every node of a kind, in the text's order" in {
    val page = parsePage("Example, [[First]] and ''[[Second|another]]''")
    findNode(page)(target) shouldBe Some("First")
    collectNodes(page)(target) shouldBe Vector("First", "Second")
    findNode(page) { case call: WtTemplate => call } shouldBe None
  }

  it should "leave the links in a template's parameter to the reading with values" in {
    val page = parsePage("[[First]] {{Box|[[Second]] {{Row|x=[[Third]]}}}} [[Fourth]]")
    collectNodes(page)(target) shouldBe Vector("First", "Fourth")
    nodesWithValues(page).collect(target).toVector shouldBe
      Vector("First", "Second", "Third", "Fourth")
  }

  it should "give a text back as it was" in {
    val text = "== Head ==\n{{Box\n| a = [[Link|text]] <!-- note -->\n}}\n* item\n"
    getText(parsePage(text)) shouldBe text
  }

  it should "read broken markup as text" in {
    val page = parsePage("a ]] b }} [[ c {{ d [[Link]]")
    nodesWithValues(page).collect(target).toVector shouldBe Vector("Link")
  }

  it should "lose what follows a tag that is never closed, as Sweble reads it" in {
    val page = parsePage("[[First]] <nowiki> [[Second]]")
    nodesWithValues(page).collect(target).toVector shouldBe Vector("First")
  }

  it should "fail with Sweble's own errors for a text or a title it cannot read" in {
    an[EngineException] should be thrownBy parsePage("{{a|" * 20000 + "}}" * 20000)
    a[LinkTargetException] should be thrownBy parsePage("", "text")
  }

  it should "read several texts at once" in {
    val threads = Executors.newFixedThreadPool(8)
    given ExecutionContext = ExecutionContext.fromExecutorService(threads)
    try
      val names = Await.result(
        Future.traverse((1 to 400).toVector)(n =>
          Future(TemplateParser.parse(s"{{Box|{{Row|[[Link $n]]}}}}", "Row"))
        ),
        1.minute
      )
      names.flatten.flatMap(_.getParamOpt("1")) shouldBe
        (1 to 400).map(n => s"[[Link $n]]").toVector
    finally threads.shutdown()
  }
