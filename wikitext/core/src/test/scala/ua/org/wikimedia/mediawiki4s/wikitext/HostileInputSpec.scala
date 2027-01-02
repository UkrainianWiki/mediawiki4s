package ua.org.wikimedia.mediawiki4s.wikitext

import java.lang.management.ManagementFactory
import java.util.concurrent.TimeUnit

import scala.util.Try

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}

/** Texts made to be slow or to overflow the stack: each is read in time that grows with its length,
  * and nesting takes no stack.
  */
class HostileInputSpec extends AnyFlatSpec with Matchers:

  private val Times = 100_000
  private val NestedTimes = 20_000
  private val DeepList = "*" * (NestedTimes * 2)

  /** Nearly as many as MediaWiki reads, with room for those of a value. */
  private val DeepTimes = 4_900

  /** Far above the time of a reader whose time grows with the text, on a slow machine too, and
    * below that of one that looks at the rest of the text again and again.
    */
  private val MostSeconds = 10L

  /** The same for rows, each of which is made in a small table of its own. */
  private val MostRowSeconds = 30L

  /** So many blanks beside a row. */
  private val Gap = 100

  /** As long as most values, and longer than what tells most of them apart. */
  private val LongName = "x" * 64

  private val files = NamespaceInfo(
    Namespace.File,
    "Файл",
    Some("File"),
    NamespaceInfo.Case.FirstLetter,
    content = false,
    subpages = false
  )

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector(files)))

  private def times(text: String): String = text * Times

  /** `opening` and `closing` around each other, deep enough that a reader which looks at all that
    * is inside once more at each level needs far more than [[MostSeconds]].
    */
  private def nested(opening: String, closing: String): String =
    opening * NestedTimes + "a" + closing * NestedTimes

  /** Unclosed tags of every name the wiki has, one after another. */
  private val everyTag =
    syntax.words.extensionTags.toVector.sorted.map(tag => s"<$tag>").mkString

  private val inputs = Vector(
    "{{" -> times("{{"),
    "{{a|" -> times("{{a|"),
    "{{{" -> times("{{{"),
    "[[" -> times("[["),
    "[[a|" -> times("[[a|"),
    "-{" -> times("-{"),
    "<ref>" -> times("<ref>" * 3),
    "<ref " -> times("<ref " * 5),
    "<!--" -> times("<!--" * 3),
    "a line of ==" -> times("\n=="),
    "{{a}}" -> times("{{a}}"),
    "{{a| closed" -> (times("{{a|") + times("}}")),
    "{ closed" -> (times("{") + times("}")),
    "[[a closed" -> (times("[[a") + times("]]")),
    "-{a closed" -> (times("-{a") + times("}-")),
    "-{{{a| closed" -> (times("-{{{a|") + times("}}}-")),
    "brackets of every kind" -> times("{{a|[[b|-{c|\n==d"),
    "comments between many open brackets" ->
      ("[[a" * 5000 + times("<!--c-->x") + "]]" * 5000),
    "comments on one line" -> times("<!--c-->"),
    "comments on one line of their own" -> ("\n" + times("<!--c--> ") + "x"),
    "comments with lines of their own" -> times("\n <!--c--> <!--d--> "),
    "comments in a heading" -> ("==a==" + times(" <!--c-->")),
    "blanks before comments" -> ("\n" + times(" ") + times("<!--c-->")),
    "comments without >" -> ("\n" + times("<!--c" * 3)),
    "tags of every name" -> everyTag * (Times * 3 / syntax.words.extensionTags.size),
    "tags of names no wiki has" -> (1 to Times).map(n => s"<a$n>").mkString,
    "< without >" -> times("<"),
    "one long name after <" -> ("<" + times("a")),
    "a closing tag without >" -> ("<ref>" + times("</ref ")),
    "closing tags of others" -> ("<ref>" * 100 + times("</pre>")),
    "blanks after a closing tag" -> ("<ref></ref" + times(" ")),
    "<includeonly in capitals" -> times("<INCLUDEONLY>" * 3),
    "arguments" -> ("{{a" + times("|b=c=d") + "}}"),
    "= in one argument" -> ("{{a|" + times("===") + "}}"),
    "a line of =" -> times("==="),
    "lines of one =" -> ("{{a|" + times("\n=")),
    "headings" -> times("\n== a =="),
    "blanks in a heading" -> ("==a" + times(" ") + "b" + times(" ")),
    "closing brackets" -> ("{{a|" + times("}}}")),
    "closing brackets of the other kind" -> ("[[" + times("}}]")),
    "tags that hold wikitext" -> times("<ref>{{a}}</ref>"),
    "open brackets in a tag" -> ("<ref>" + times("{{a|") + "</ref>"),
    "deep braces in a tag" -> ("<ref>" + times("{") + times("}") + "</ref>"),
    "open tags in a tag" -> ("<poem>" + times("<ref>" * 3) + "</poem>"),
    "[[File:a|" -> times("[[File:a|"),
    "[[File:a|]]" -> times("[[File:a|]]"),
    "[[File:a| before links" -> (times("[[File:a|") + times("[[b]]")),
    "[[File:a| closed" -> (times("[[File:a|") + times("]]")),
    "files with a link each" -> times("[[File:a|[[b]]]]"),
    "links in one caption" -> ("[[File:a" + times("|[[b|c]]") + "]]"),
    "links in a caption without end" -> ("[[File:a" + times("|[[b|c]]")),
    "[[a|b before one end" -> (times("[[a|b") + "]]"),
    "links" -> times("[[a|b]]"),
    "links around calls" -> times("[[{{a}}|{{b}}]]"),
    "one target" -> ("[[" + times("a") + "]]"),
    "one target of codes" -> ("[[" + times("%41") + times("&amp;") + "&#" + times("9") + ";]]"),
    "one target of &" -> ("[[" + times("&a") + "]]"),
    "one target of ../" -> ("[[" + times("../") + "]]"),
    "one label" -> ("[[a|" + times("[") + "]]]"),
    "comments in brackets" -> times("[<!--b-->[a]<!--c-->]"),
    "headings with links" -> times("\n== [[a]] =="),
    "headings around headings" -> times("== [[a|\n"),
    "headings in headings" -> (times("== -{b\n") + times("\n}- ==")),
    "links in headings of names" -> nested("[[x{{\n=", "=\n}}]]"),
    "links around headings of names" -> nested("=[[x{{\n", "\n}}]]=\n"),
    "headings in headings of names" -> nested("[[x{{\n=-{\n=", "=\n}-=\n}}]]"),
    "links in headings after a # of names" -> nested("[[x{{a#\n=", "=\n}}]]"),
    "links after a # of names" -> nested("[[x{{a#", "}}]]"),
    "headings in headings after a # of names" -> nested("[[x{{a#\n=-{\n=", "=\n}-=\n}}]]"),
    "names with comments and marks in headings" ->
      nested("[[x{{<!--c-->\n=<noinclude>", "</noinclude>=<!--c-->\n}}]]"),
    "single [" -> times("[ "),
    "open links in tags" -> times("<ref>[[File:a|</ref>")
  )

  private final case class Timed(nodes: Vector[Node], nanos: Long)

  /** Reads `text` on a thread with a small stack, and tells the CPU time of that thread. */
  private def read(text: String): Timed = SmallStack:
    val threads = ManagementFactory.getThreadMXBean
    val before = threads.getCurrentThreadCpuTime
    val nodes = Wikitext.parse(text, syntax).nodes
    Timed(nodes, threads.getCurrentThreadCpuTime - before)

  behavior of "Wikitext.parse"

  inputs.foreach: (what, text) =>
    it should s"read $what without looking at the rest again and again" in {
      read(text): Unit
      val reading = read(text)
      withClue(s"${reading.nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
        reading.nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
      Spans.areWhole(Span(0, text.length), reading.nodes) shouldBe true
    }

  /** Pages with much that is broken, beside the [[inputs]]. */
  private val broken = Vector(
    "tags that take the end of the next" -> times("<ref>a<ref>b</ref>"),
    "tags without their angle" -> times("<ref name=\"a\"\nb<ref>c</ref>"),
    "quotes in tags" -> ("<ref " + times("\"'") + "<>a</ref>"),
    "ends of tags" -> times("</ref>") * 2,
    "ends of comments" -> times("-->") * 2,
    "ends of brackets" -> times("a]] b}} ") * 2,
    "ends of tables after blanks" -> times("\n" + " " * 20 + "|}}"),
    "open links and their ends" -> (times("[[a ") + times("b]] ") + times("c]] ")),
    "calls in a value that took them" ->
      ("{{a|b=<ref>" + times("{{a}} {{a|") + "<ref>c</ref>}}"),
    "values that took a call each" -> times("{{a|<ref>{{a}}<ref>c</ref>}}"),
    "one parameter many times" -> ("{{a" + times("|b=c") + "}}"),
    "many parameters twice" ->
      ("{{a" + ((1 to Times) ++ (1 to Times)).map(n => s"|b$n=c").mkString + "}}"),
    "parameters twice in calls in calls" -> nested("{{a|b=c|b=", "}}"),
    "calls in names of parameters" -> nested("{{a|", "=1|c=2}}"),
    "many calls in names of parameters" ->
      ("{{a|" * 2_000 + times("{{b}}") + "x" + "=1|c=2}}" * 2_000),
    "values in one another that begin alike" ->
      (s"{{a|b=$LongName|b=$LongName" * DeepTimes + "z" + "}}" * DeepTimes),
    "values in one another that are alike but for comments" ->
      (s"{{a|b=$LongName<!--c-->|b=$LongName" * DeepTimes + "}}" * DeepTimes),
    "tags with calls deep in calls" ->
      ("{{a|b=" * 2_000 + times("<ref>{{a}}<ref>c</ref>") + "}}" * 2_000),
    "calls of many templates around tags" ->
      ((1 to 2_000).map(n => s"{{a$n|b=").mkString + times("<ref>{{a}}<ref>c</ref>") +
        "}}" * 2_000),
    "tags that take the ends of calls deep in calls" ->
      ("{{a|b=" * DeepTimes + times("<ref>}}{{a}}{{b}}<ref>c</ref>") + "}}" * DeepTimes),
    "tags without an end that have calls in themselves" ->
      ("{{a|b=" + times("<ref {{a}} ") + "<br>}}"),
    "tags without wikitext" -> times("<math>a<math>b</math>"),
    "openings in one tag without wikitext" -> ("<math>" + times("<mat ") * 2 + "</math>"),
    "names that end links" -> times("[[a|{{b]]}}"),
    "ends of links between comments" -> (times("[[a") + times("]<!--c-->") + times("]<!--c")),
    "quotes in tags with a < in each" -> times("<ref a=\"<b\" '<c'>d</ref>"),
    "calls behind open brackets" -> (times("[ ") + times("{{x}}")),
    "names with the end of a link behind open brackets" -> (times("[ ") + times("{{a]]}}")),
    "calls behind many ends of links and a comment" ->
      (times("[[a ") + times("]]") + "<!--c-->" + times("{{x}}")),
    "tags that take the ends of calls of many templates" ->
      ((1 to DeepTimes).map(n => s"{{a$n|b=").mkString +
        times("<ref>}}{{a1}}{{b}}<ref>c</ref>") + "}}" * DeepTimes),
    "a bracket in each name" -> times("{{a[b|c=1|c=2}}"),
    "a name of many open links" -> ("{{a" + times("[[b ") + "|c=1|c=2}}"),
    "a name of many links" -> ("{{a#" + times("[[b]]") + "|c=1|c=2}}")
  )

  behavior of "Document.faults"

  (inputs ++ broken).foreach: (what, text) =>
    it should s"tell what is broken in $what without looking at the rest again and again" in {
      val page = SmallStack(Wikitext.parse(text, syntax))
      val nanos = SmallStack:
        val threads = ManagementFactory.getThreadMXBean
        val before = threads.getCurrentThreadCpuTime
        page.faults.map(_.span.start) shouldBe sorted
        threads.getCurrentThreadCpuTime - before
      withClue(s"${nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
        nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
    }

  /** Pages whose calls are many or deep, or whose names and values are long. */
  private val calls = Vector(
    "many calls" -> times("{{a|b}}"),
    "calls nested in names" -> (times("{{") + "a" + times("}} ")),
    "calls nested in names of functions" -> (times("{{") + "a" + times("}}:")),
    "calls nested in names with arguments" -> (times("{{") + "a" + times("|b}}")),
    "one name of many comments" -> ("{{" + times("a<!--c-->") + "}}"),
    "one name of codes" -> ("{{" + times("&amp;") + "}}"),
    "one call with many arguments" -> ("{{a" + times("|b<!--c-->=d") + times("|e") + "}}"),
    "one call with many names" ->
      ("{{a" + (1 to NestedTimes).map(n => s"|$n=b").mkString + "}}"),
    "one value of many comments" -> ("{{a|" + times("b<!--c-->") + "}}"),
    "one value of many links" -> ("{{a|" + times("[<!--c-->[b]]") + "}}")
  )

  behavior of "Document.templates"

  calls.foreach: (what, text) =>
    it should s"read $what without looking at the rest again and again" in {
      val page = SmallStack(Wikitext.parse(text, syntax))
      val nanos = SmallStack:
        val threads = ManagementFactory.getThreadMXBean
        val before = threads.getCurrentThreadCpuTime
        page.templates("a"): Unit
        // The first call holds the others, so its name and values are the longest.
        page.templates.headOption.foreach: call =>
          call.name: Unit
          (1 to Times).foreach(n => call.value(n.toString))
        threads.getCurrentThreadCpuTime - before
      withClue(s"${nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
        nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
    }

  private def deep(opening: String, closing: String): String =
    opening * DeepTimes + "a" + closing * DeepTimes

  /** Pages with many places to change, and the names to set in each call. */
  private val changed = Vector(
    "one parameter of many calls" -> (times("{{a|b=c}}"), Vector("b")),
    "a new parameter of many calls" -> (times("{{a\n| b = c}}"), Vector("d")),
    "many parameters of one call" ->
      ("{{a" + (1 to Times).map(n => s"|b$n=c").mkString + "}}", (1 to Times).map(n => s"b$n")),
    "many new parameters of one call" -> ("{{a}}", (1 to Times).map(n => s"b$n")),
    "one parameter of many without a name" -> ("{{a" + times("|b") + "}}", Vector("1")),
    "calls after many open tags" -> (times("<ref> ") + times("{{a|b=c}}"), Vector("b")),
    "nested calls after a mark" -> (
      "<noinclude></noinclude>" + s"{{a|b=c|${"x" * 200}|" * DeepTimes + "}}" * DeepTimes,
      Vector("b")
    ),
    "nested calls with a new line each" -> (deep(s"{{a\n|c=${"x" * 50}", "}}"), Vector("d")),
    "calls in many tags" -> (times("<ref>{{a|b=c}}</ref>"), Vector("b"))
  )

  behavior of "Document.edited"

  changed.foreach:
    case (what, (text, names)) =>
      it should s"change $what without looking at the rest again and again" in {
        val page = SmallStack(Wikitext.parse(text, syntax))
        val nanos = SmallStack:
          val threads = ManagementFactory.getThreadMXBean
          val before = threads.getCurrentThreadCpuTime
          val edits = page.templates("a").flatMap(call => names.map(call.set(_, "e=<b>")))
          page.edited(edits.reverse).length should be > text.length
          threads.getCurrentThreadCpuTime - before
        withClue(s"${nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
          nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
      }

  /** Values with much that may hide a call of `a`; none of them has one. */
  private val hiding = Vector(
    "tags in tags" -> (times("<ref>{{b}}<poem {{c}}>") + times("</poem></ref>")),
    "tags with a call in the opening tag" -> times("<ref {{b}}>c</ref>"),
    "calls that begin in a tag" -> s"<ref>${times("{{b|")}</ref>",
    "calls that begin in a tag without an end" -> s"<ref ${times("{{b|")}<!--c-->",
    "names that begin in a tag" -> s"<ref>${times("{{b<!--c-->")}</ref>",
    "calls that begin beside tags" -> s"<ref>${times("{{b|<nowiki/>")}</ref>",
    "calls that stand in one another in a tag" ->
      s"<nowiki>${times("{{b|")}${times("}}")}${times("}}}")}</nowiki>",
    "one long opening tag" -> s"<ref ${times("<ref {{b|")}>c</ref>",
    "many names in one tag" -> s"<ref ${(1 to Times).map(n => s"{{b$n|").mkString} />",
    "braces in a tag" -> s"<nowiki>${times("{{{{{")}</nowiki>",
    "comments that do not end in a tag" -> s"<nowiki>${times("<!--{{b")}</nowiki>",
    "comments in a tag" -> s"<gallery>${times("<!--{{a}}-->")}</gallery>"
  )

  hiding.foreach: (what, value) =>
    it should s"look for hidden calls in $what once" in {
      val text = s"{{a|b=$value}}"
      val page = SmallStack(Wikitext.parse(text, syntax))
      val nanos = SmallStack:
        val threads = ManagementFactory.getThreadMXBean
        val before = threads.getCurrentThreadCpuTime
        page.edited(Vector(page.templates.head.set("b", "c"))) shouldBe "{{a|b=c}}"
        threads.getCurrentThreadCpuTime - before
      withClue(s"${nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
        nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
    }

  it should "look for hidden calls once for all calls that stand in one another" in {
    val page = Wikitext.parse(deep("{{a|b=<ref {{c}}>d</ref>", "}}"), syntax)
    val threads = ManagementFactory.getThreadMXBean
    val before = threads.getCurrentThreadCpuTime
    page.templates("a").count(call => Try(call.remove("b")).isFailure) shouldBe DeepTimes - 1
    page.templates("a").foreach(call => call.remove("b", Swallowed.Drop): Unit)
    val nanos = threads.getCurrentThreadCpuTime - before
    withClue(s"${nanos / 1_000_000} ms of CPU time: "):
      nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
  }

  /** Pages whose calls stand in one another, and the parameter to remove from each. */
  private val removed = Vector(
    "calls in values" -> (deep("{{a|c=", "|b=1}}"), "b"),
    "calls in names" -> (deep("{{", "|b=1}} "), "b"),
    "calls before numbers" -> (deep("{{a|xxx|", "}}"), "1"),
    "calls in captions" -> (deep("{{a|c=[[File:a|", "]]|b=1}}"), "b"),
    "calls in headings" -> (deep("{{a|c=\n=", "=\n|b=1}}"), "b"),
    "calls beside tags" -> (deep("{{a|c=<ref>{{a|b=1}}</ref>", "|b=<ref>1</ref>}}"), "b"),
    "calls beside comments" -> (deep("{{a|c=<!--c-->", "<!--c-->|b=1}}"), "b"),
    "calls after a mark" ->
      ("<noinclude></noinclude>" + deep("{{a|c=<ref>1</ref>", "|b=<ref>1</ref>}}"), "b"),
    "calls after an open comment that only others see" ->
      ("<includeonly><!--</includeonly>" + deep(s"{{a|c=${"x" * 200}", "|b=1}}"), "b")
  )

  removed.foreach:
    case (what, (text, name)) =>
      it should s"remove from $what without looking at the rest again and again" in {
        val page = SmallStack(Wikitext.parse(text, syntax))
        val nanos = SmallStack:
          val threads = ManagementFactory.getThreadMXBean
          val before = threads.getCurrentThreadCpuTime
          val calls = page.templates.filter(_.position(name).isDefined)
          calls.size should be >= DeepTimes
          page.edited(calls.map(_.remove(name))).length should be < text.length
          threads.getCurrentThreadCpuTime - before
        withClue(s"${nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
          nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
      }

  it should "refuse removals in one another without looking at the rest again and again" in {
    val page = Wikitext.parse(
      "<noinclude></noinclude>" + deep("{{a|b=<ref>1</ref>", "}}"),
      syntax
    )
    val threads = ManagementFactory.getThreadMXBean
    val before = threads.getCurrentThreadCpuTime
    val edits = page.templates.map(_.remove("b", Swallowed.Drop))
    an[IllegalArgumentException] should be thrownBy page.edited(edits)
    val nanos = threads.getCurrentThreadCpuTime - before
    withClue(s"${nanos / 1_000_000} ms of CPU time: "):
      nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
  }

  it should "refuse each removal alone without looking at the rest again and again" in {
    val page = Wikitext.parse(
      "<noinclude></noinclude>" + "{{a|b=" * DeepTimes + "<ref " + "}}" * DeepTimes,
      syntax
    )
    val threads = ManagementFactory.getThreadMXBean
    val before = threads.getCurrentThreadCpuTime
    page.templates.count(call => Try(call.remove("b")).isFailure) shouldBe DeepTimes
    val nanos = threads.getCurrentThreadCpuTime - before
    withClue(s"${nanos / 1_000_000} ms of CPU time: "):
      nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
  }

  it should "remove many parameters of one call without looking at the rest again and again" in {
    val names = (1 to Times).map(n => s"b$n").toVector
    val source = "{{a" + names.map(name => s"|$name=c").mkString + "}}"
    val threads = ManagementFactory.getThreadMXBean
    val before = threads.getCurrentThreadCpuTime
    val page = Wikitext.parse(source, syntax)
    val call = page.templates.head
    page.edited(names.map(call.remove)) shouldBe "{{a}}"
    val nanos = threads.getCurrentThreadCpuTime - before
    withClue(s"${nanos / 1_000_000} ms of CPU time: "):
      nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
  }

  /** Pages with tables made to be slow, and how many tables each has. */
  private val tables = Vector(
    "tables in one another" -> (times("{|\n|\n"), Times),
    "tables in one another that close" -> (times("{|\n| a\n") + times("|}\n"), Times),
    "tables in rows without a cell" -> (times("{|\n|-\n"), Times),
    "tables one after another" -> (times("{|\n| a\n|}\n"), Times),
    "a line of ||" -> ("{|\n" + times("||||||||||||||||||||"), 1),
    "a line of !!" -> ("{|\n!" + times("!!!!!!!!!!<"), 1),
    "a line of { in a table" -> ("{|\n|" + times("{ {{ "), 1),
    "a cell that covers all" ->
      ("{|\n| rowspan=99999999999 colspan=99999999999 | a\n" + times("|-\n| b\n"), 1),
    "rows with a covered cell each" -> ("{|\n" + times("|-\n| rowspan=2 | a || b\n"), 1),
    "rows under a covered column" -> ("{|\n| rowspan=65534 | a\n" + times("|-\n| b\n"), 1),
    "attributes that never end" -> ("{|\n" + times("| rowspan=\"2 ' = colspan ="), 1),
    "blank lines" -> ("{|\n| a\n" + times("\n  \n"), 1),
    "lines of :" -> ("{|\n| a\n" + times(":::::\n"), 1),
    "calls after a header" -> ("{|\n! a\n" + times("{{b}} {{c}}\n"), 1),
    "captions" -> ("{|\n" + times("|+ a || b\n"), 1),
    "comments between marks" -> ("{|\n" + times("|<!--a-->-\n|<!--b-->| c\n"), 1),
    "headings and tables" -> (times("== a ==\n{|\n| b\n|}\n"), Times),
    "tables in tags" -> (times("<ref>\n{|\n| b\n|}</ref>"), Times),
    "headings in headings around a table" ->
      ("{|\n| a\n" + times("== -{b\n") + times("\n}- =="), 1),
    "links to the web that do not end" -> ("{|\n| " + times("[http://a "), 1),
    "links that do not end" -> ("{|\n| " + times("[[a|"), 1),
    "tags that do not end" -> ("{|\n| " + times("<b <i "), 1),
    "cells in HTML" -> ("{|\n| a" + times("<td>b</td>\n"), 1),
    "HTML tables that begin in no cell" ->
      ("{|\n| a" + times("<table>\n") + times("</table>"), Times + 1),
    "HTML tables in one another" -> (times("<table><tr><td>a\n"), Times),
    "HTML tables in one another that close" ->
      (times("<table><td>a") + times("</table>"), Times),
    "tables of both kinds in one another" ->
      (("{|\n| a <table><tr><td>\n") * (Times / 2), Times),
    "calls in HTML tables in one another" ->
      ("{|\n| a" + times("<table><td>") + times("\n{{a}}"), Times + 1),
    "ends of HTML tables" -> ("<table><td>" + times("</table></td>"), 1),
    "HTML tables without the end of their tag" -> ("<table><td>" + times("<table "), 1),
    "rows in HTML without a cell" -> ("<table>" + times("<tr>\n{{a}}"), 1),
    "lines that begin with a call" -> ("{|\n| a\n" + times("{{b}} c\n"), 1),
    "cells that go on in one column" ->
      ("{|\n" + times("|-\n| rowspan=65534 colspan=9 | a\n"), 1),
    "quotes" -> ("{|\n| " + times("''a'''''"), 1),
    "marks of kept pieces" -> ("{|\n| " + times("\ufffc1\ufffc{{a}}"), 1)
  )

  behavior of "Document.tables"

  tables.foreach:
    case (what, (text, count)) =>
      it should s"read $what without looking at the rest again and again" in {
        val nanos = SmallStack:
          val threads = ManagementFactory.getThreadMXBean
          val before = threads.getCurrentThreadCpuTime
          val page = Wikitext.parse(text, syntax)
          page.tables should have size count
          page.tables.foreach: table =>
            table.section: Unit
            table.records: Unit
            table.column("a"): Unit
            table.rows.foreach(_.cells.foreach(_.words: Unit))
          threads.getCurrentThreadCpuTime - before
        info(s"${nanos / 1_000_000} ms")
        withClue(s"${nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
          nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
      }

  /** Each text holds all those below it, so none is kept. */
  it should "give the text of each of many cells in one another" in {
    val times = Times / 10
    val nanos = SmallStack:
      val threads = ManagementFactory.getThreadMXBean
      val before = threads.getCurrentThreadCpuTime
      val cells = Wikitext.parse("{|\n|\n" * times, syntax).tables.flatMap(_.rows).flatMap(_.cells)
      cells.map(_.text.length.toLong).sum should be > 5L * times * times / 3
      cells.head.text shouldNot be theSameInstanceAs cells.head.text
      threads.getCurrentThreadCpuTime - before
    withClue(s"${nanos / 1_000_000} ms of CPU time: "):
      nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
  }

  private val cells = "a [[b]] {{c|d}}"

  private val guarded = Vector(
    "a row of two cells" -> s"{|\n${s"|-\n| $cells || @\n" * NestedTimes}|}",
    "cells of one line in HTML" ->
      s"<table>${s"<tr><td>$cells</td><td>@</td></tr>" * NestedTimes}</table>",
    "tables in one another" -> ("{|\n| @\n" * NestedTimes + "|}\n" * NestedTimes),
    "tables in HTML in one another" ->
      ("<table><caption>a</caption>b<tr><td>@" * NestedTimes + "</td></tr></table>" * NestedTimes)
  )

  behavior of "TableGuard"

  guarded.foreach: (what, text) =>
    it should s"compare $NestedTimes changes, each in $what, in a time that grows with them" in {
      val pieces = text.split('@').toVector
      val places = pieces.init.scanLeft(-1)((at, piece) => at + piece.length + 1).tail
      val changes = places.map(at => Edit.Change(Span(at, at + 1), "[//example.org e] ''f''<br>"))
      val after = pieces.mkString("[//example.org e] ''f''<br>")
      val nanos = SmallStack:
        val threads = ManagementFactory.getThreadMXBean
        val before = threads.getCurrentThreadCpuTime
        val pages = Vector(text, after).map(Wikitext.parse(_, syntax))
        TableGuard.damage(pages.head, changes, pages.last) shouldBe None
        threads.getCurrentThreadCpuTime - before
      info(s"${nanos / 1_000_000} ms")
      nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
    }

  Vector(
    "one after another" -> "{|\n| a\n| b\n|}\n" * (NestedTimes * 4),
    "in one another" -> "{|\n| a\n" * (NestedTimes * 4)
  ).foreach: (what, tables) =>
    it should s"compare the end of a line in a page of tables $what in a time that grows with them" in {
      val (before, after) = (s"$tables{|\n| @\n|}", s"$tables{|\n| x\ny\n|}")
      val at = before.indexOf('@')
      val nanos = SmallStack:
        val pages = Vector(before, after).map(Wikitext.parse(_, syntax))
        val threads = ManagementFactory.getThreadMXBean
        val start = threads.getCurrentThreadCpuTime
        TableGuard.damage(
          pages.head,
          Vector(Edit.Change(Span(at, at + 1), "x\ny")),
          pages.last
        ) shouldBe None
        threads.getCurrentThreadCpuTime - start
      info(s"${nanos / 1_000_000} ms")
      nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
    }

  private val Marks = s"|-\n| $cells || b\n"
  private val Tags = s"<tr><td>$cells</td><td>b</td></tr>"

  private val Notes = "<ref name=x>a</ref><ref name=x/><references/>"

  private val withRows = Vector(
    "one table" -> s"{|\n${Marks * NestedTimes}|}",
    "one table in HTML" -> s"<table>${Tags * NestedTimes}</table>",
    "tables of their own" -> s"{|\n$Marks|}\n" * NestedTimes,
    "tables in HTML of their own" -> s"<table>$Tags</table>" * NestedTimes,
    "a table with long blanks" ->
      s"<table>${s"\n${" " * Gap}$Tags${" " * Gap}\n" * NestedTimes}</table>",
    "a table with many |-" -> s"{|\n${s"$Marks|-\n" * NestedTimes}|}",
    "a table with footnotes" -> s"{|\n${s"|-\n| $Notes\n| $Notes\n" * NestedTimes}|}",
    "a table behind links" ->
      s"${times("[[a|b]]")}<table>${Tags * NestedTimes}</table>"
  )

  withRows.foreach: (what, text) =>
    it should s"add $NestedTimes rows to $what and remove as many in a time that grows with them" in {
      val cells = Vector("x", "[[y]]")
      val nanos = SmallStack:
        val threads = ManagementFactory.getThreadMXBean
        val before = threads.getCurrentThreadCpuTime
        val page = Wikitext.parse(text, syntax)
        val adds = page.tables.flatMap(table => table.rows.map(table.addRow(cells, _)))
        val removes = page.tables.flatMap(_.rows).map(_.remove)
        adds.size shouldBe NestedTimes
        val changed = Wikitext.parse(page.edited(adds ++ removes), syntax)
        changed.tables.flatMap(_.rows).size shouldBe NestedTimes
        threads.getCurrentThreadCpuTime - before
      info(s"${nanos / 1_000_000} ms")
      nanos should be < TimeUnit.SECONDS.toNanos(MostRowSeconds)
    }

  it should "add many rows below one in a time that grows with them" in {
    val page = Wikitext.parse(s"{|\n| ${cells * NestedTimes}\n|}", syntax)
    val nanos = SmallStack:
      val threads = ManagementFactory.getThreadMXBean
      val before = threads.getCurrentThreadCpuTime
      page.edited(Vector.fill(NestedTimes)(page.tables.head.addRow(Vector("x")))): Unit
      threads.getCurrentThreadCpuTime - before
    info(s"${nanos / 1_000_000} ms")
    nanos should be < TimeUnit.SECONDS.toNanos(MostRowSeconds)
  }

  it should "remove rows of tables in one another in a time that grows with them" in {
    val text = "{|\n| a\n|-\n| b\n" * NestedTimes + "|}\n" * NestedTimes
    val nanos = SmallStack:
      val threads = ManagementFactory.getThreadMXBean
      val before = threads.getCurrentThreadCpuTime
      val page = Wikitext.parse(text, syntax)
      page.edited(page.tables.map(_.rows.head.remove)): Unit
      threads.getCurrentThreadCpuTime - before
    info(s"${nanos / 1_000_000} ms")
    nanos should be < TimeUnit.SECONDS.toNanos(MostRowSeconds)
  }

  private val deepLists = Vector(
    "a list in the old text with a long line behind it" ->
      ("<table><tr><td>\n@</td></tr></table>" + "y" * (NestedTimes * 20), s"$DeepList q", "x"),
    "a list in the new text with a long line behind it" ->
      ("<table><tr><td>\n@</td></tr></table>" + "y" * (NestedTimes * 20), "x", s"$DeepList q"),
    "a list in many tables" -> (
      "<table><tr><td>a" * NestedTimes + "<table><tr><td>\n@</td></tr></table>" +
        "</td></tr></table>" * NestedTimes,
      "x",
      s"${"*" * (NestedTimes / 4)} q"
    )
  )

  deepLists.foreach: (what, texts) =>
    it should s"compare $what in a time that grows with it" in {
      val (page, old, text) = texts
      val at = page.indexOf('@')
      val nanos = SmallStack:
        val pages = Vector(old, text).map(one => Wikitext.parse(page.replace("@", one), syntax))
        pages.foreach(_.lists)
        val threads = ManagementFactory.getThreadMXBean
        val start = threads.getCurrentThreadCpuTime
        TableGuard.damage(
          pages.head,
          Vector(Edit.Change(Span(at, at + old.length), text)),
          pages.last
        ) shouldBe None
        threads.getCurrentThreadCpuTime - start
      info(s"${nanos / 1_000_000} ms")
      nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
    }

  behavior of "Document.tables"

  it should "look at a page without a table once" in {
    val text = times("{{a|b={ c }}} {{{d}}} [[e]]\n" * 4)
    val threads = ManagementFactory.getThreadMXBean
    val before = threads.getCurrentThreadCpuTime
    Wikitext.parse(text, syntax).tables shouldBe empty
    val nanos = threads.getCurrentThreadCpuTime - before
    info(s"${nanos / 1_000_000} ms for ${text.length} characters")
    nanos should be < TimeUnit.SECONDS.toNanos(1)
  }

  private val lists = Vector(
    "one line of marks" -> "*" * 1_000_000,
    "one line of terms" -> (";" * 1_000_000 + " : a" * 1000),
    "terms with as many ends" -> (";" * Times + ":a" * Times),
    "terms in a tag that does not end" -> (";" * Times + " <b>" + ":a" * Times),
    "lines that go one deeper each" -> (1 to 3000).map("*" * _ + " a\n").mkString,
    "deep lines and short ones" -> ("*" * 1000 + " a\n* b\n") * 1000,
    "many items" -> times("* a\n"),
    "many lists" -> times("* a\n\n") * 4,
    "terms on every line" -> times("; a : b\n"),
    "a term with links that do not end" -> ("; " + times("[http://a ") + ": b"),
    "a term with addresses" -> ("; " + times("http://a:: ") + ": b"),
    "a term with a long address" -> ("; http://" + "a:" * 1_000_000 + " : b"),
    "a term with tags that do not end" -> ("; " + times("<b <i ") + ": b"),
    "a term with quotes" -> ("; " + times("''a'''''") + ": b"),
    "colons in one term" -> ("; <b>" + times(":")),
    "categories after blanks" -> ("* a\n" + times("[[Category:A]] \n")),
    "blanks before categories" -> ("* a" + times(" ") + times("[[Category:A]]")),
    "links over lines" -> times("* [[a|\n]]\n"),
    "tags on one line" -> ("* " + times("<ref name=a/>")),
    "tags for text as it is" -> times("<pre>* a\n"),
    "lists in tags" -> times("<ref>\n* a</ref>"),
    "HTML lists in one another" -> times("<ul><li>"),
    "HTML lists in one another that close" -> (times("<ul><li>a") + times("</li></ul>")),
    "HTML lists right in one another" -> (times("<ul>") + times("</ul>")),
    "items of one HTML list" -> ("<ul>" + times("<li>a") * 2),
    "ends of items alone" -> times("</li>") * 2,
    "items among <div>s" -> (times("<div>") + times("<li></li>")),
    "ends of lists among <div>s" -> (times("<ul><li>") + "<table><td>" + times("</ul></div>")),
    "lists in HTML and of marks in turn" -> times("<ul>\n* a\n"),
    "cells with an open list each" -> ("<table>" + times("<td><ul><li>a")),
    "tables in items" -> times("<ul><li>\n{|\n|\n* a\n|}"),
    "HTML lists without the end of their tag" -> times("<ul") * 2,
    "HTML lists in tags with tables" -> times("<ref><ul><li><table><td>a</table></ul></ref>")
  )

  behavior of "Document.lists"

  lists.foreach: (what, text) =>
    it should s"read $what without looking at the rest again and again" in {
      val nanos = SmallStack:
        val threads = ManagementFactory.getThreadMXBean
        val before = threads.getCurrentThreadCpuTime
        val page = Wikitext.parse(text, syntax)
        Iterator
          .iterate(page.lists)(_.flatMap(_.items).flatMap(_.lists))
          .takeWhile(_.nonEmpty)
          .foreach(_.foreach(_.items.foreach(_.words: Unit)))
        threads.getCurrentThreadCpuTime - before
      info(s"${nanos / 1_000_000} ms")
      withClue(s"${nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
        nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
    }

  behavior of "TreeReader"

  it should "read many small parts of a long text without looking at the rest" in {
    val source = times("<ref>x")
    val nodes =
      (0 until Times).map(n => TreeReader.read(source, Span(n * 6, n * 6 + 6), syntax))
    nodes.count(_.size == 1) shouldBe Times
  }

  Vector(
    "<onlyinclude>" -> (times("<onlyinclude>") + "</onlyinclude>"),
    "<onlyinclude></onlyinclude>" -> times("<onlyinclude></onlyinclude>"),
    "</onlyinclude>" -> ("<onlyinclude>" + times("</onlyinclude>")),
    "<noinclude>" -> times("<noinclude>"),
    "<NOINCLUDE>" -> times("<NOINCLUDE>")
  ).foreach: (what, source) =>
    it should s"read $Times times $what in a page that is transcluded" in {
      val threads = ManagementFactory.getThreadMXBean
      val before = threads.getCurrentThreadCpuTime
      val nodes =
        TreeReader.read(source, Span(0, source.length), syntax, Reading.Transcluded)
      val nanos = threads.getCurrentThreadCpuTime - before
      Spans.areWhole(Span(0, source.length), nodes) shouldBe true
      withClue(s"${nanos / 1_000_000} ms of CPU time: "):
        nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
    }

  /** Pages with tags of HTML made to be slow, and how many each has. */
  private val htmlTags = Vector(
    "tags that never close" -> (times("<b>") * 2, Times * 2),
    "tags in tags" -> (times("<b>") + times("</b>"), Times * 2),
    "ends without a beginning" -> (times("</b>") * 2, Times * 2),
    "tags that cross" -> (times("<b><i>") + times("</b></i>"), Times * 4),
    "tags that cross one by one" -> (times("<b><i></b></i>"), Times * 4),
    "items without an end" -> ("<ul>" + times("<li>") + "</ul>", Times + 2),
    "items without an end, and ends around them" ->
      ("<li>" + times("<ul><li></ul>"), Times * 3 + 1),
    "a tag of many attributes" -> ("<b " + times("a=b ") + ">", 1),
    "a tag of many names" -> ("<b " + times("a") + ">", 1),
    "an attribute of calls" -> ("<b a=\"" + times("{{t}}") + "\">", 1),
    "an attribute of <nowiki>" -> ("<b a=\"" + times("<nowiki> </nowiki>c") + "\">", 1),
    "attributes of calls" -> ("<b " + times("a={{t}} ") + ">", 1),
    "attributes of <nowiki>, each in a tag" -> (times("<b a=<nowiki>c</nowiki>>"), Times),
    "an attribute of blanks" -> ("<b a=\"" + times(" \n") + "\">", 1),
    "quotes that never close" -> ("<b " + times("a=\"") + ">", 1),
    "tags without their angle" -> (times("<span "), 0),
    "a tag of comments" -> ("<b" + times("<!--c-->") + ">", 1),
    "a tag open in each cell" -> ("{|" + times("\n| <div>") + "\n|}", Times),
    "an end in each cell" -> ("<div>{|" + times("\n| </div>") + "\n|}</div>", Times + 2),
    "tables of HTML in tables" ->
      (times("<table><tr><td><b>") + times("</b></td></tr></table>"), Times * 8),
    "calls in calls" -> (deep("{{t|<b>", "}}"), DeepTimes),
    "extensions in a row" -> (times("<ref><b></b></ref>"), Times * 2),
    "headings" -> (times("\n==<b>=="), Times)
  )

  behavior of "Document.tags"

  htmlTags.foreach:
    case (what, (text, count)) =>
      it should s"read $what without looking at the rest again and again" in {
        val page = SmallStack(Wikitext.parse(text, syntax))
        val nanos = SmallStack:
          val threads = ManagementFactory.getThreadMXBean
          val before = threads.getCurrentThreadCpuTime
          page.tags.size shouldBe count
          page.tags.foreach(tag => (tag.end, tag.attributes): Unit)
          threads.getCurrentThreadCpuTime - before
        withClue(s"${nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
          nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
      }

  /** Pages with bold and italic texts made to be slow, and how many each has. */
  private val quotes = Vector(
    "marks in one line" -> (times("''a ") * 2, Times),
    "marks in a line each" -> (times("''a\n") * 2, Times * 2),
    "marks of both" -> (times("'''''a ") * 2, Times),
    "texts that cross" -> (times("''a'''b''c'''"), Times * 2),
    "apostrophes" -> (times("''''''''''"), 1),
    // One bold mark is an apostrophe and an italic one: 50,000 bold texts and one italic.
    "bold marks behind letters, which are uneven" ->
      (times("'''a b") + "'''c''", Times / 2 + 1),
    "a mark of comments" -> (times("'<!--a-->"), 1),
    "marks in labels" -> (times("[[a|''b]]"), Times),
    "marks in cells" -> ("{|" + times("\n| ''a") + "\n|}", Times),
    "marks in calls in calls" -> (deep("{{t|''", "}}"), DeepTimes),
    "footnotes in one text" -> ("''" + times("<ref>''</ref>"), Times + 1)
  )

  behavior of "Document.emphasis"

  quotes.foreach:
    case (what, (text, count)) =>
      it should s"read $what without looking at the rest again and again" in {
        val page = SmallStack(Wikitext.parse(text, syntax))
        val nanos = SmallStack:
          val threads = ManagementFactory.getThreadMXBean
          val before = threads.getCurrentThreadCpuTime
          page.emphasis.size shouldBe count
          threads.getCurrentThreadCpuTime - before
        withClue(s"${nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
          nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
      }

  /** Pages with links to the web made to be slow, and how many each has. */
  private val webLinks = Vector(
    "brackets that never close" -> (times("[https://a ") * 2, Times * 2),
    "bare addresses" -> (times("https://a ") * 2, Times * 2),
    "links in brackets" -> (times("[https://a b] "), Times),
    "brackets in lines of their own" -> (times("[https://a b\n"), Times),
    "one long address" -> ("https://a/" + times("abcdefghij"), 1),
    "one long address in brackets" -> ("[https://a/" + times("abcdefghij") + " b]", 1),
    "one address of marks" -> ("https://a/" + times(",.") + "b", 1),
    "one address of codes" -> ("https://a/" + times("&amp;"), 1),
    "an address of calls" -> ("https://a/" + times("{{t}}"), 1),
    "an address of comments" -> ("https://a/" + times("<!--c-->b"), 1),
    "protocols without an address" -> (times("https:// "), 0),
    "brackets before protocols" -> (times("[[[[https://a"), Times),
    "blanks behind an address" -> (times("[https://a ") + times(" "), Times),
    "a cell for each address" -> ("{|" + times("\n| https://a/b||c") + "\n|}", Times),
    "calls in calls" -> (deep("{{t|https://a ", "}}"), DeepTimes),
    "tags in tags" -> (times("<ref>https://a ") + times("</ref>"), Times),
    "parts of a file" -> ("[[File:a" + times("|https://a") + "]]", Times),
    "parts of a file with a bracket each" -> ("[[File:a" + times("|[https://a b") + "]]", Times),
    "options of a file" -> ("[[File:a" + times("|[https://a b]|link=c") + "]]", Times),
    "headings" -> (times("\n==https://a=="), Times),
    "captions in captions" -> (times("[[File:a|https://a ") + times("]]"), Times),
    "labels in labels" -> (times("[[a|<ref>https://a ") + times("</ref>]]"), Times),
    "angles behind an address" -> ("https://a/b" + times("<c>>d"), 1),
    "tables in tables" -> (times("{|\n| https://a/b\n") + times("|}\n"), Times),
    "tables in tables that never close" -> (times("{|\n| https://a/b\n"), Times),
    "tables of HTML in tables" ->
      (times("<table><tr><td> https://a/b ") + times("</td></tr></table>"), Times)
  )

  behavior of "Document.webLinks"

  webLinks.foreach:
    case (what, (text, count)) =>
      it should s"read $what without looking at the rest again and again" in {
        val page = SmallStack(Wikitext.parse(text, syntax))
        val nanos = SmallStack:
          val threads = ManagementFactory.getThreadMXBean
          val before = threads.getCurrentThreadCpuTime
          page.webLinks.size shouldBe count
          page.webLinks.foreach(link => (link.target, link.words): Unit)
          threads.getCurrentThreadCpuTime - before
        withClue(s"${nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
          nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
      }

  /** What may stand behind a table in the page when a cell gets the end of a link. */
  private val besideLinks = Vector(
    "tags in a row" -> times("<ref>[//a b</ref>"),
    "tags in tags" -> (times("<ref>[//a ") + times("</ref>")),
    "tags of two names in one another" -> (times("<poem><ref>[//a ") + times("</ref></poem>")),
    "tags in links" -> (times("[[a|<ref>[//a ") + times("</ref>]]")),
    "files in files" -> (times("[[File:a|[//a ") + times("]]")),
    "parts of a file" -> ("[[File:a" + times("|[//a b") + "]]"),
    "comments in beginnings" -> times("[<!--a-->//a "),
    "comments in tags" -> ("<ref>" + times("<!--a-->[//a ]") + "</ref>"),
    "tables in tags" ->
      "<ref><table><td>[//a b</td><td>c]</td></table></ref>" * (Times / 2),
    "marks written as calls" -> ("\n{|" + times("\n| a {{ ! }}<!--b-->{{!}} c]") + "\n|}")
  )

  behavior of "Document.edited with a link to the web in a cell"

  besideLinks.foreach: (what, text) =>
    it should s"look at $what without looking at the rest again and again" in {
      val page = SmallStack:
        Wikitext.parse(s"<table><td>one</td><td>two]</td></table>\n$text", syntax)
      val nanos = SmallStack:
        val threads = ManagementFactory.getThreadMXBean
        val before = threads.getCurrentThreadCpuTime
        val cell = page.tables.flatMap(_.rows).flatMap(_.cells).find(_.text == "one").get
        an[EditRefusedException] should be thrownBy
          page.edited(Vector(cell.set("[<!--c-->//example.org x")))
        threads.getCurrentThreadCpuTime - before
      info(s"${nanos / 1_000_000} ms")
      withClue(s"${nanos / 1_000_000} ms of CPU time for ${text.length} characters: "):
        nanos should be < TimeUnit.SECONDS.toNanos(MostSeconds)
    }
