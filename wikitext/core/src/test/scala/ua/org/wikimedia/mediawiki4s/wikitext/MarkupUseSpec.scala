package ua.org.wikimedia.mediawiki4s.wikitext

import java.lang.management.ManagementFactory
import java.util.concurrent.TimeUnit

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{MarkupWords, Namespace, NamespaceInfo, TitleCodec}

class MarkupUseSpec extends AnyFlatSpec with Matchers:

  private val templates = NamespaceInfo(
    Namespace.Template,
    "Шаблон",
    Some("Template"),
    NamespaceInfo.Case.FirstLetter,
    content = false,
    subpages = true
  )

  private def words(texts: String*): Set[MarkupWords.Word] =
    texts.map(MarkupWords.Word(_, caseSensitive = false)).toSet

  private val pagename: Set[MarkupWords.Word] =
    Set("НАЗВА_СТОРІНКИ", "PAGENAME").map(MarkupWords.Word(_, caseSensitive = true))

  private val syntax = WikiSyntax.of(
    TitleCodec(Vector(templates)),
    MarkupWords(
      extensionTags = Set("ref", "poem", "nowiki", "gallery"),
      functions = Map(
        "if" -> words("#якщо", "#if"),
        "tag" -> words("#tag"),
        "lc" -> words("НР", "LC"),
        "uc" -> words("ВР", "UC"),
        "pagename" -> pagename
      ),
      variables = Map("pagename" -> pagename),
      others = Map(
        "notoc" -> words("__БЕЗ_ЗМІСТУ__", "__NOTOC__"),
        "index" -> Set(MarkupWords.Word("__INDEX__", caseSensitive = true)),
        "forcetoc" -> words("＿＿目次強制＿＿"),
        "subst" -> words("ПІДСТ:", "SUBST:"),
        "safesubst" -> words("SAFESUBST:"),
        "msgnw" -> words("MSGNW:")
      ),
      protocols = Vector("https://")
    )
  )

  private val switches = Set("notoc", "index", "forcetoc", "hiddencat")

  private def usedIn(text: String): MarkupUse = Wikitext.parse(text, syntax).markupUsed(switches)

  private def tagged(names: String*) = MarkupUse(tags = names.toSet)
  private def functions(names: String*) = MarkupUse(functions = names.toSet)
  private def variables(names: String*) = MarkupUse(variables = names.toSet)
  private def switched(names: String*) = MarkupUse(switches = names.toSet)
  private val nothing = MarkupUse.Empty

  private val cases = Vector(
    "a function around a variable" ->
      ("{{#if:{{PAGENAME}}|a}}" -> (functions("if") ++ variables("pagename"))),
    "the words of the wiki's language, in any case where that is allowed" ->
      ("{{#ЯКЩО:{{НАЗВА_СТОРІНКИ}}|{{нр:A}}}}" ->
        (functions("if", "lc") ++ variables("pagename"))),
    "a function that has the name of a variable" -> ("{{PAGENAME:x}}" -> functions("pagename")),
    "a call after msgnw: and safesubst:" ->
      ("{{safesubst:lc:A}}{{msgnw:uc:a}}{{ SAFESUBST: PAGENAME }}" ->
        (functions("lc", "uc") ++ variables("pagename"))),
    "a call with subst:, which a page that is shown leaves as written" ->
      ("{{subst:lc:A}}{{підст:PAGENAME}}{{subst:#if:{{uc:a}}|b}}" -> functions("uc")),
    "a call that a template makes with subst: only where it is substituted" ->
      ("{{{{{|safesubst:}}}#if:{{ {{{ | safesubst: }}} PAGENAME}}|{{{{{|safesubst:}}}#tag:ref|a}}}}" ->
        (functions("if", "tag") ++ variables("pagename") ++ tagged("ref"))),
    "a call whose name begins with another parameter" ->
      ("{{{{{a|safesubst:}}}#if:b}}{{{{{|c}}}#if:b}}" -> nothing),
    "templates named as functions and variables" ->
      ("{{if:x}}{{PAGENAME|x}}{{pagename}}{{#if}}" -> nothing),
    "a function that the wiki does not have" -> ("{{#nosuch:x}}" -> nothing),
    "a parameter named as a variable" -> ("{{{PAGENAME}}}" -> nothing),
    "calls in names, values and defaults" ->
      ("{{ {{lc:A}} | {{uc:b}} = {{{c|{{#if:d|e}}}}} }}" -> functions("lc", "uc", "if")),
    "a tag made by #tag:" ->
      ("{{#tag: Ref <!-- a -->|{{lc:A}}|name=b}}" -> (tagged("ref") ++ functions("tag", "lc"))),
    "a tag made by #tag: that only the wiki can tell" ->
      ("{{#tag:{{{1}}}|x}}{{#tag:ref{{{1}}}|x}}" -> functions("tag")),
    "a tag made by #tag: that the wiki does not have" ->
      ("{{#tag:nosuch|x}}" -> functions("tag")),
    "tags, and what is in those that hold wikitext" ->
      ("<ref>{{uc:a}}</ref><Poem>x</Poem>" -> (tagged("ref", "poem") ++ functions("uc"))),
    "tags that hold no wikitext" ->
      ("<nowiki>{{lc:A}} __NOTOC__</nowiki><gallery>a|{{uc:a}}</gallery>" ->
        tagged("nowiki", "gallery")),
    "a comment" -> ("<!-- <ref/> {{lc:A}} __NOTOC__ -->" -> nothing),
    "switches in the words of the wiki" -> ("a__БЕЗ_ЗМІСТУ__b" -> switched("notoc")),
    "a switch in another case, where that is allowed" ->
      ("__notoc__ __index__" -> switched("notoc")),
    "a switch that does not begin with _" -> ("＿＿目次強制＿＿" -> switched("forcetoc")),
    "switches that nobody has" -> ("__NOSUCH__ __NOTOC_ _NOTOC__" -> nothing),
    "switches side by side" -> ("_____NOTOC____INDEX__" -> switched("notoc", "index")),
    "two switches with the same underscores, the first of which takes them" ->
      ("__NOTOC__INDEX__" -> switched("notoc")),
    "switches in headings, tags and values" ->
      ("== a __NOTOC__ ==\n<ref>__INDEX__</ref>{{A|b=＿＿目次強制＿＿}}" ->
        (switched("notoc", "index", "forcetoc") ++ tagged("ref"))),
    "a switch in a function's value with a = after it, and in a default" ->
      ("{{#if:a|__NOTOC__<b class=\"c\">}}{{{a|__INDEX__ = b}}}" ->
        (functions("if") ++ switched("notoc", "index"))),
    "a switch before a = in a function that a template makes with subst:" ->
      ("{{{{{|safesubst:}}}#if:a|__NOTOC__<b class=\"c\">}}" ->
        (functions("if") ++ switched("notoc"))),
    "switches in the names of calls, of parameters and of their arguments" ->
      ("{{A__NOTOC__|__INDEX__=b}}{{{__NOTOC__|}}}" -> nothing),
    "links" -> ("[[A|{{lc:B}} __NOTOC__]]" -> (functions("lc") ++ switched("notoc"))),
    "nothing at all" -> ("" -> nothing)
  )

  behavior of "Document.markupUsed"

  cases.foreach:
    case (what, (text, expected)) =>
      it should s"tell what is used: $what" in {
        usedIn(text) shouldBe expected
      }

  it should "find only the switches that are asked for, and one whose words are not known never" in {
    val page = Wikitext.parse("__NOTOC__ __INDEX__ __HIDDENCAT__", syntax)
    page.markupUsed(Set("index", "hiddencat")) shouldBe switched("index")
    page.markupUsed(Set.empty) shouldBe nothing
  }

  it should "tell of a template what the page itself has, or what the pages that call it get" in {
    val source =
      "<noinclude>{{lc:A}}__NOTOC__</noinclude><includeonly>{{uc:a}}__INDEX__</includeonly>"
    usedIn(source) shouldBe functions("lc") ++ switched("notoc")
    Wikitext.parseTranscluded(source, syntax).markupUsed(switches) shouldBe
      functions("uc") ++ switched("index")
  }

  it should "read long and deep texts in time that grows with their length" in {
    val times = 100_000
    val mostSeconds = 10L
    val threads = ManagementFactory.getThreadMXBean
    val texts = Vector("{{#if:", "{{{a|", "_", "__NOTOC", "__NOTOC__", "<ref>{{lc:", "{{#tag:")
    texts.foreach: text =>
      val nanos = SmallStack:
        val before = threads.getCurrentThreadCpuTime
        usedIn(text * times).functions.size should be <= 2
        threads.getCurrentThreadCpuTime - before
      withClue(text)(TimeUnit.NANOSECONDS.toSeconds(nanos) should be < mostSeconds)
  }

  "MarkupUse" should "join what two texts use" in {
    val both = tagged("ref") ++ functions("if") ++ tagged("poem") ++ variables("pagename")
    both shouldBe MarkupUse(
      tags = Set("ref", "poem"),
      functions = Set("if"),
      variables = Set("pagename")
    )
    both.isEmpty shouldBe false
    (nothing ++ nothing).isEmpty shouldBe true
  }
