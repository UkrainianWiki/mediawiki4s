package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.collection.immutable.VectorMap
import scala.util.Random

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PageCase

/** Pages made at random of all that the renderer reads, but for files. */
object RandomPages:

  private val Templates = VectorMap(
    "Шаблон:A" -> "b",
    "Шаблон:Row" -> "|-\n| {{{1}}} || c",
    "Шаблон:Head" -> "== {{{1|a}}} ==\nb",
    "Шаблон:List" -> "* a\n* {{{1}}}",
    "Шаблон:Bold" -> "<div class=\"a\">'''{{{1|}}}'''</div>",
    "Шаблон:Pre" -> "<pre class=\"b\">{{{1}}} a</pre>",
    "Шаблон:Link" -> "[[{{{1}}}|b]]",
    "Шаблон:Cat" -> "\n[[Категорія:Є|{{{1|}}}]]",
    "Є" -> "a",
    "A" -> "#ПЕРЕНАПРАВЛЕННЯ [[Є]]",
    "Категорія:Є" -> "a",
    "Приклад/a" -> "a"
  )

  private val Texts = Vector("a", "b c", " ", "\n", "\n", "\n\n", "ї", "&nbsp;", "&amp;", "1", "0")

  private val Pieces =
    (Vector(
      "\n{|\n",
      "\n{| class=\"a\"\n",
      "\n|}\n",
      "\n|-\n",
      "\n| ",
      "\n! ",
      "||",
      "!!",
      "|",
      "\n|+"
    )
      ++ Vector("\n----\n", "__TOC__", "__NOTOC__", "__FORCETOC__", "'''", "''", "'''''")
      ++ Vector("\n== a ==\n", "\n== b c ==\n", "\n=== A ===\n", "\n== 0 ==\n", "\n==", "==\n", "=")
      ++ Vector(
        "\n= ї&nbsp;«б» =\n",
        "<h2>",
        "</h2>",
        "<h3 id=\"b\" class=\"c c\">",
        "</h3>",
        "_",
        "%20"
      )
      ++ Vector("\n* ", "\n# ", "\n: ", "\n; ", "\n** ", ":", "\n ", "\n a", "-{", "}-")
      ++ Vector(
        "<b>",
        "</b>",
        "<i>",
        "</i>",
        "<br>",
        "<div>",
        "</div>",
        "<span class=\"a\">",
        "</span>"
      )
      ++ Vector(
        "<p>",
        "</p>",
        "<ul>",
        "<li>",
        "</li>",
        "</ul>",
        "<blockquote>",
        "</blockquote>",
        "<td>"
      )
      ++ Vector("<center>", "</center>", "<sup>", "</sup>", "<small>", "</small>", "<tt>", "<hr>")
      ++ Vector(
        "<nowiki>",
        "</nowiki>",
        "<nowiki/>",
        "<nowiki>'''a''' <b> -{ </nowiki>",
        "<!-- a -->"
      )
      ++ Vector(
        "<pre>",
        "</pre>",
        "<pre class=\"a b a\" style='c:\"d\"'>\n",
        "<nowiki>\n* a</nowiki>"
      )
      ++ Vector(
        " ?",
        " :",
        " »",
        "« ",
        "\u0338",
        "<",
        ">",
        "&",
        "&#39;",
        "&lt;b&gt;",
        "\"",
        "&eacute;"
      )
      ++ Vector(
        "{{A}}",
        "{{Row|a}}",
        "{{Head|a}}",
        "{{Head}}",
        "{{List|b}}",
        "{{Bold|a}}",
        "{{Pre|<b>}}"
      )
      ++ Vector("[[", "]]", "[[", "]]", "[[Є]]", "[[a|", "[[Є|b c]]", "[[Немає|", "]]ми", "«[[Є]]»")
      ++ Vector("[[#a|b]]", "[[/a/]]", "[[Приклад]]", "[[:Є#b c]]", "[[a%20b]]", "[[Є", "|b]]")
      ++ Vector("[[Категорія:Є]]", "\n[[Категорія:Є|b]]\n", "[[:Категорія:a]]", "[[Категорія:b|")
      ++ Vector("[[de:a]]", "\n[[fr:b]]", "[[:de:a|b]]", "[[far:b#ї]]", "[[here:Є]]", "[[:")
      ++ Vector("{{Link|Є}}", "{{Link|b}}", "{{Cat}}", "{{Cat|b}}", "[[mailto", "[[Обговорення:Є]]")
      ++ Vector("[http://a.b c]", "[http://a.b]", "[http://a.b", "http://a.b/c", "[//a.b/ї d]", "]")
      ++ Vector(
        "http://",
        "[mailto:a b]",
        "https://a.b/?c=%20&d=1",
        ".",
        ";",
        ")",
        "(",
        "[",
        "&lt;"
      )
      ++ Vector("&nbsp;", "[[http://a.b c]]", "[[#a|http://a.b]]", "{{Link|http://a.b}}", "/../")
      ++ Vector("RFC 12", "PMID&nbsp;3", "RFC ", "[https://www.mediawiki.org/a#b c]", "mailto:a@b")
      ++ Vector("{{#tag:nowiki|a<b>}}", "{{#tag:pre|<nowiki>a</nowiki>b|class=c}}"))

  /** `count` pages; one in four is long. */
  def pages(seed: Long, count: Int): Vector[PageCase] =
    val random = Random(seed)
    Vector.tabulate(count): n =>
      val length = 1 + random.nextInt(if random.nextInt(4) == 0 then 40 else 10)
      val text = Vector.fill(length)(one(random, if random.nextInt(3) == 0 then Texts else Pieces))
      PageCase(s"random-${n + 1}", "Приклад", text.mkString, Templates)

  private def one(random: Random, all: Vector[String]): String = all(random.nextInt(all.size))
