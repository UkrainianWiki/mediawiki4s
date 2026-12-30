package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle

import Expanding.*
import Problem.Kind

/** The messages that a page asks for, beside those that the site has. */
class MessagesSpec extends AnyFlatSpec with Matchers:

  import MessagesSpec.*

  "A message that a page asks for" should "have the text that the source gives" in {
    val source = Told(Map("dot-separator" -> Some("[$1{{lc:A}}]")))
    val done = expand("{{int:Dot-separator|x}}", source)
    done.text shouldBe "[xa]"
    done.problems shouldBe empty
  }

  it should "be shown by its key when the wiki lacks it" in {
    val done = expand("{{int:Dot-separator}}", Told(Map("dot-separator" -> None)))
    done.text shouldBe "⧼Dot-separator⧽"
    done.problems shouldBe empty
  }

  it should "leave the call as it is written when the source does not know" in {
    for call <- Vector("{{int:Dot-separator}}", "{{MediaWiki:Dot-separator}}") do
      val done = expand(s"a $call", Told(Map.empty))
      done.text shouldBe s"a $call"
      done.problems.map(_.kind) shouldBe Vector(Kind.MessageNotKnown("dot-separator"))
  }

  it should "stand for its page, which is not there" in {
    def page(text: Option[String]) =
      expand("{{MediaWiki:Dot-separator|x}}", Told(Map("dot-separator" -> text)))
    page(Some("$1{{{1}}}")).text shouldBe "$1x"
    page(None).text shouldBe "[[:MediaWiki:Dot-separator]]"
    page(None).problems shouldBe empty
  }

  it should "not be told missing in one language, since another may have it" in {
    val done = expand("{{MediaWiki:Dot-separator/de}}", Told(Map("dot-separator/de" -> None)))
    done.problems.map(_.kind) shouldBe Vector(Kind.MessageNotKnown("dot-separator/de"))
  }

  it should "be asked for once a page, and not at all when the site has it" in {
    val source = Told(Map("one" -> Some("1"), "two" -> None))
    expand("{{int:one}}{{int:One}}{{MediaWiki:One}}{{int:two}}{{int:two}}", source): Unit
    source.asked.toVector shouldBe Vector(Vector("one", "two"))
    val usual = Told(Map.empty)
    expand("{{int:parentheses|a}}", usual).problems shouldBe empty
    usual.asked shouldBe empty
  }

  it should "be asked for once when the source does not know it" in {
    val source = Told(Map.empty)
    expand("{{int:one}}{{int:one}}", source).problems.size shouldBe 2
    source.asked.size shouldBe 1
  }

  it should "be asked for together with the others that the page names itself" in {
    val source = Told(Map("one" -> Some("{{int:four}}"), "two" -> Some("2"), "four" -> Some("4")))
    val page = "{{int:one|{{int:Two}}}}<!-- {{int:five}} -->{{int:{{lc:Two}}}}{{int:parentheses}}"
    expand(page, source).text should startWith("42")
    source.asked.toVector shouldBe Vector(Vector("one", "two"), Vector("four"))
  }

  it should "not be asked for beyond so many a page" in {
    val limits = Limits.Default.copy(messages = 2)
    val source = Told(Map("one" -> Some("1"), "two" -> None, "three" -> Some("3")))
    val done = expand("{{int:one}}{{int:two}}{{int:three}}{{int:one}}{{int:two}}", source, limits)
    done.text shouldBe "1⧼two⧽{{int:three}}1⧼two⧽"
    done.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("messages"))
    source.asked.flatten.toVector shouldBe Vector("one", "two")
  }

  it should "count apart from what the site has" in {
    val limits = Limits.Default.copy(messages = 0)
    expand("{{int:parentheses|a}}", Told(Map.empty), limits).problems shouldBe empty
    expand("{{int:one}}", Told(Map.empty), limits).problems.map(_.kind) shouldBe
      Vector(Kind.OverLimit("messages"))
  }

  it should "end when each names two new ones" in {
    val source = Growing()
    val done = expand("{{int:a}}", source)
    done.text shouldBe "{{int:a}}"
    done.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("messages"))
    source.asked shouldBe Limits.Default.messages
  }

  it should "be one in another language as the source tells of its whole key" in {
    val call = "{{int:Dot-separator/de}}"
    expand(call, Told(Map("dot-separator/de" -> Some("Punkt")))).text shouldBe "Punkt"
    val lacking = expand(call, Told(Map("dot-separator/de" -> None)))
    lacking.text shouldBe "⧼Dot-separator/de⧽"
    lacking.problems shouldBe empty
    val unknown = expand(call, Told(Map("dot-separator" -> Some("."))))
    unknown.problems.map(_.kind) shouldBe Vector(Kind.MessageNotKnown("dot-separator/de"))
  }

  it should "take no question for a key that is empty" in {
    val source = Told(Map.empty)
    expand("{{int:}}{{int: }}", source).problems shouldBe empty
    source.asked shouldBe empty
  }

  it should "count towards what is held, also when its call is given up" in {
    val limits = Limits.Default.copy(includeBytes = 50)
    val comment = "<!--" + "c" * 600 + "-->"
    val source = Told(Map("one" -> Some(s"a$comment"), "two" -> Some(s"b$comment")))
    val done = expand("{{int:one}}{{int:one}}{{int:two}}", source, limits)
    done.text shouldBe "aa{{int:two}}"
    done.problems.map(_.kind) shouldBe Vector(Unsupported.TooLong.kind)
    val left = expand("{{#if:{{int:one}}|{{#language:1}}}}{{int:two}}", source, limits)
    left.problems.map(_.kind) shouldBe Vector(Kind.NoFunction("language"), Unsupported.TooLong.kind)
  }

  it should "hold nothing that is taken for the mark of a tag" in {
    val mark = expand("<ref>a</ref>").marked
    val source = Told(Map("one" -> Some(mark)))
    expand("<ref>a</ref>{{int:one}}", source).tags.size shouldBe 1
    expand("<ref>a</ref>{{int:one}}", source).text should startWith("<ref>a</ref>?")
  }

  "The pages of a wiki" should "have the messages that the wiki has changed" in {
    val pages = Map("MediaWiki:Zz one/de" -> "eins $1", "MediaWiki:Zz" -> "", "Zz two" -> "no")
    val source = PageSource.of(pages.map((name, text) => PageTitle(name) -> text))
    source.messages(Vector("zz_one/de", "zz", "zz_two")) shouldBe
      Map("zz_one/de" -> MessageAnswer.Found("eins $1"), "zz" -> MessageAnswer.Found(""))
    expand("{{int:zz one/de|a}}", source).text shouldBe "eins a"
    expand("{{int:zz two}}", source).problems.map(_.kind) shouldBe
      Vector(Kind.MessageNotKnown("zz_two"))
  }

object MessagesSpec:

  /** A wiki without pages, and with `messages`, `None` for one that it lacks. */
  final class Told(messages: Map[String, Option[String]]) extends PageSource:
    val asked: mutable.ArrayBuffer[Vector[String]] = mutable.ArrayBuffer.empty
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
      titles.map(_ -> PageAnswer.Missing).toMap
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = titles.map(_ -> false).toMap
    override def messages(keys: Vector[String]): Map[String, MessageAnswer] =
      asked += keys
      messages.view
        .filterKeys(keys.contains)
        .mapValues(_.fold(MessageAnswer.Missing)(MessageAnswer.Found(_)))
        .toMap

  /** A wiki in which each message names two more. */
  final class Growing extends PageSource:
    var asked: Int = 0 // scalafix:ok DisableSyntax.var
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = Map.empty
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    override def messages(keys: Vector[String]): Map[String, MessageAnswer] =
      asked += keys.size
      keys.map(key => key -> MessageAnswer.Found(s"{{int:${key}a}}{{int:${key}b}}")).toMap
