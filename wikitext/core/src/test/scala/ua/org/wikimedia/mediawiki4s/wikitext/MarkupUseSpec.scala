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
        "toc" -> words("__TOC__"),
        "index" -> Set(MarkupWords.Word("__INDEX__", caseSensitive = true)),
        "hiddencat" -> Set(MarkupWords.Word("__HIDDENCAT__", caseSensitive = true)),
        "forcetoc" -> words("＿＿目次強制＿＿", "__FORCETOC__"),
        "subst" -> words("ПІДСТ:", "SUBST:"),
        "safesubst" -> words("SAFESUBST:"),
        "msgnw" -> words("MSGNW:")
      ),
      protocols = Vector("https://"),
      switches = Set.empty
    )
  )

  private val switches = Set("toc", "notoc", "index", "forcetoc", "hiddencat", "nosuch")

  private def usedIn(text: String): MarkupUse = Wikitext.parse(text, syntax).markupUsed(switches)

  private def tagged(names: String*) = MarkupUse(tags = names.toSet)
  private def functions(names: String*) = MarkupUse(functions = names.toSet)
  private def variables(names: String*) = MarkupUse(variables = names.toSet)
  private def switched(names: String*) = MarkupUse(switches = names.toSet)
  private val nothing = MarkupUse.Empty

  /** What MediaWiki 1.47 does with these texts was looked up in its container: which call is a
    * function, which switches the page has (`scripts/wikitext-truth.sh names`).
    */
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
    "a call after a parameter that is safesubst: or nothing where nobody gives it" ->
      ("{{{{{a|safesubst:}}}lc:A}}{{{{{subst|}}}uc:a}}{{{{{a| }}}{{{b|}}}#if:c}}{{{{{|}}}PAGENAME}}" ->
        (functions("lc", "uc", "if") ++ variables("pagename"))),
    "a parameter without a text of its own beside a call's word" ->
      ("{{safesubst:{{{a|}}}lc:A}}{{{{{a|}}}safesubst:uc:a}}{{{{{a||safesubst:}}}#if:b}}" ->
        functions("lc", "uc", "if")),
    "a call after a parameter that is something else, or that stays as written" ->
      ("{{{{{a|x}}}lc:A}}{{{{{a}}}lc:A}}{{{{{a|subst:}}}lc:A}}" -> nothing),
    "templates named as functions and variables" ->
      ("{{if:x}}{{PAGENAME|x}}{{pagename}}{{#if}}" -> nothing),
    "a function that the wiki does not have" -> ("{{#nosuch:x}}" -> nothing),
    "a parameter named as a variable" -> ("{{{PAGENAME}}}" -> nothing),
    "calls in names, values and defaults" ->
      ("{{ {{lc:A}} | {{uc:b}} = {{{c|{{#if:d|e}}}}} }}" -> functions("lc", "uc", "if")),
    "calls, tags and switches in a default after the first, where nobody looks" ->
      ("{{{a|b|{{lc:A}}<ref/>__NOTOC__}}}{{{a|{{uc:a}}|b}}}" -> functions("uc")),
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
    "two switches with the same underscores, the first of one kind" ->
      ("__NOTOC__FORCETOC__" -> switched("notoc")),
    "__TOC__ before all others with the same underscores" ->
      ("__NOTOC__TOC__ __HIDDENCAT__TOC__" -> switched("toc")),
    "a switch in any case before one whose case matters" ->
      ("__INDEX__NOTOC__" -> switched("notoc")),
    "a switch that is left when another is taken out" ->
      ("__IN__NOTOC__DEX__" -> switched("notoc", "index")),
    "no switch around the place of the contents" -> ("__IN__TOC__DEX__" -> switched("toc")),
    "switches in a function's first argument" ->
      ("{{lc:__NOTOC__}}{{#якщо:a __INDEX__|b}}" ->
        (functions("lc", "if") ++ switched("notoc", "index"))),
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
    val page = Wikitext.parse("__NOTOC__ __INDEX__ __NOSUCH__", syntax)
    page.markupUsed(Set("index", "nosuch")) shouldBe switched("index")
    page.markupUsed(Set.empty) shouldBe nothing
  }

  it should "tell of a template what the page itself has, or what the pages that call it get" in {
    val source =
      "<noinclude>{{lc:A}}__NOTOC__</noinclude><includeonly>{{uc:a}}__INDEX__</includeonly>"
    usedIn(source) shouldBe functions("lc") ++ switched("notoc")
    Wikitext.parseTranscluded(source, syntax).markupUsed(switches) shouldBe
      functions("uc") ++ switched("index")
  }

  it should "find the words of a Turkish wiki" in {
    val turkish = WikiSyntax.of(
      TitleCodec(Vector(templates)),
      MarkupWords(
        Set.empty,
        Map("int" -> words("İNT", "INT")),
        Map.empty,
        Map.empty,
        Vector.empty,
        Set.empty
      )
    )
    def isCalled(text: String) =
      Wikitext.parse(text, turkish).markupUsed(Set.empty) == functions("int")
    Vector("{{İNT:a}}", "{{İnt:a}}", "{{INT:a}}", "{{int:a}}", "{{i\u0307nt:a}}")
      .filterNot(isCalled) shouldBe empty
    isCalled("{{ınt:a}}") shouldBe false
  }

  it should "read long and deep texts in time that grows with their length" in {
    val open = Vector("{{#if:", "{{{a|", "_", "__NOTOC", "__NOTOC__", "<ref>{{lc:", "{{#tag:")
      .map(text => text -> (text * (_: Int)))
    val closed = Vector(
      "{{#if:" -> "}}",
      "{{lc:__NOTOC__" -> "}}",
      "{{#if:a|b=" -> "}}",
      "{{{a|" -> "}}}",
      "{{{a|b|" -> "}}}",
      "{{{{{a|" -> "}}}lc:A}}",
      "{{ {{{a|}}}" -> "}}",
      "<ref>{{#tag:ref|" -> "}}</ref>"
    ).map((begin, end) => s"$begin…$end" -> ((times: Int) => begin * times + end * times))
    (open ++ closed).foreach: (what, text) =>
      val (short, long) = (text(Times), text(Times * Longer))
      secondsOf(short): Unit
      val (few, many) = (secondsOf(short), secondsOf(long))
      withClue(s"$what: $few s, then $many s: "):
        many should be < (few + Noise) * Longer * Slack
  }

  private val Times = 20_000
  private val Longer = 8

  /** Quadratic time takes `Longer` times as much as this allows, over the noise. */
  private val Slack = 2.5
  private val Noise = 0.05

  private def secondsOf(text: String): Double =
    val threads = ManagementFactory.getThreadMXBean
    val nanos = SmallStack:
      val before = threads.getCurrentThreadCpuTime
      usedIn(text).functions.size should be <= 2
      threads.getCurrentThreadCpuTime - before
    nanos.toDouble / TimeUnit.SECONDS.toNanos(1)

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
