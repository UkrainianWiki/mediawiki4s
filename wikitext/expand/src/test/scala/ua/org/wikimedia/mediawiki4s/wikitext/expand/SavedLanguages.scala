package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.nio.charset.StandardCharsets.UTF_8

import scala.io.Source
import scala.util.Using

import org.scalatest.Assertion
import org.scalatest.Assertions.{assert, fail}

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Calls, and what MediaWiki gives for each in every language that it knows, on a text of the
  * interface in that language: what `scripts/wikitext-truth.sh languages` wrote.
  */
final class SavedLanguages(wiki: Answers, asked: Vector[ujson.Value], answers: Vector[ujson.Value]):

  import SavedLanguages.{Given, Shown}

  /** The groups of calls by their names. */
  def ids: Vector[String] = asked.map(_("id").str)

  /** What the calls `id` give in each language, there and here. */
  def compared(id: String, scripting: Scripting): Vector[Given] =
    val calls = asked.find(_("id").str == id).get
    val page = PageCase.of(
      ujson.Obj("id" -> id, "title" -> "x", "text" -> "", "pages" -> calls("pages"))
    )
    val site = wiki.site.copy(ownDigits = calls.obj.get("numerals").forall(_.bool))
    val expander = Expander(site, page.source, Limits.Default, scripting)
    for
      answer <- answers.filter(_("id").str == id)
      code = answer("code").str
      (call, theirs) <- calls("calls").arr.toVector.zip(answer("given").arr)
      text = call.str.replace("$code", code)
    yield
      val ours = expander.expand(PageTitle(s"MediaWiki:Sunday/$code"), text, wiki.at)
      Given(code, text, ours.text, theirs.str, ours.problems.map(_.kind).distinct)

  /** Fails unless the calls `id` give here what they give there in all languages but `differs`, and
    * in each of those something else.
    */
  def check(id: String, scripting: Scripting, differs: Set[String]): Assertion =
    val (known, wrong) =
      compared(id, scripting).filterNot(_.isSame).partition(one => differs(one.code))
    if wrong.nonEmpty then
      val examples = wrong.take(Shown).map(_.shown).mkString("\n")
      val codes = wrong.map(_.code).distinct
      fail(s"\n${codes.size} languages: ${codes.mkString(" ")}\n$examples")
    assert(known.map(_.code).toSet == differs)

object SavedLanguages:

  /** How many differences a failed test tells whole. */
  private val Shown = 5

  final case class Given(
      code: String,
      call: String,
      ours: String,
      theirs: String,
      problems: Vector[Problem.Kind]
  ):
    def isSame: Boolean = ours == theirs && problems.isEmpty

    def shown: String = s"$code: $call\n  ours:   $ours\n  theirs: $theirs\n  $problems"

  def in(file: String): SavedLanguages =
    Using.resource(getClass.getResourceAsStream(file)): in =>
      val lines = Source.fromInputStream(in, UTF_8.name).getLines()
      val wiki = Answers.read(Iterator(lines.next()))
      val (asked, answers) = lines.map(ujson.read(_)).toVector.partition(_.obj.contains("calls"))
      SavedLanguages(wiki, asked, answers)
