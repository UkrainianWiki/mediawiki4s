package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.collection.immutable.VectorMap
import scala.util.Random

import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.FileName
import ua.org.wikimedia.mediawiki4s.wikitext.expand.PageCase

/** Pages made at random of all that the renderer reads. */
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

  private val OfFootnotes =
    Vector("<ref>a</ref>", "<ref>b c</ref>", "<ref>", "</ref>", "</ref>", "<ref name=a>", "<ref/>")
      ++ Vector(
        "<ref name=a/>",
        "<ref name=\"b c\"/>",
        "<ref name=a>a</ref>",
        "<ref name=a>b</ref>"
      )
      ++ Vector("<ref group=g>a</ref>", "<ref group=g name=a/>", "<ref group=lower-alpha>b</ref>")
      ++ Vector(
        "<ref follow=a>c</ref>",
        "<ref follow=\"b c\">",
        "<ref dir=rtl name=a>",
        "<ref nam=a>"
      )
      ++ Vector(
        "<ref name=1>a</ref>",
        "<ref dir=x>a</ref>",
        "<ref name=b>''a</ref>",
        "<ref> </ref>"
      )
      ++ Vector("<references/>", "<references/>", "<references>", "</references>", "</references>")
      ++ Vector("<references group=g/>", "<references group=lower-alpha />", "<references group=g>")
      ++ Vector("<references responsive=0/>", "<references responsive>", "{{Ref|a}}", "{{Ref|b|a}}")
      ++ Vector(
        "{{#tag:ref|a|name=a}}",
        "{{#tag:ref|a<ref>b</ref>|group=g}}",
        "{{#tag:ref|{{{1}}}}}"
      )
      ++ Vector(
        "{{#tag:references|<ref name=a>b</ref>}}",
        "{{Refs|<ref name=a>c</ref>}}",
        "{{Refs}}"
      )
      ++ Vector("{{#tag:ref|", "{{#tag:references|", "}}", "}}", "{{#if:<ref>a</ref>||b}}")

  private val WithFootnotes = Templates
    ++ Vector(
      "Шаблон:Ref" -> "<ref name=\"{{{2|}}}\">{{{1}}}</ref>{{#tag:ref|{{{1}}}|name={{{2|}}}}}",
      "Шаблон:Refs" -> "<div>\n{{#tag:references|{{{1|}}}|group={{{g|}}}}}</div>"
    )

  /** `count` pages; one in four is long. */
  def pages(seed: Long, count: Int): Vector[PageCase] = pages(seed, count, Templates, Pieces)

  /** Pages of which about half the pieces are footnotes and their lists. */
  def footnotes(seed: Long, count: Int): Vector[PageCase] =
    pages(seed, count, WithFootnotes, Pieces ++ Vector.fill(6)(OfFootnotes).flatten)

  /** Pages of which about half the pieces are pictures and what stands in them. */
  def pictures(seed: Long, count: Int): Vector[PageCase] =
    pages(seed, count, Templates, Pieces ++ Vector.fill(4)(OfPictures).flatten)
      .map(_.copy(files = Files))

  /** Pages of which most pieces are galleries and what stands in them. */
  def galleries(seed: Long, count: Int): Vector[PageCase] =
    pages(seed, count, Templates, Pieces ++ OfPictures ++ Vector.fill(8)(OfGalleries).flatten)
      .map(_.copy(files = Files))

  /** Pages of which about half the pieces are styles, footnotes and pictures. */
  def styles(seed: Long, count: Int): Vector[PageCase] =
    val ofStyles = Vector.fill(4)(OfStyles).flatten
    pages(seed, count, WithStyles, Pieces ++ ofStyles ++ OfFootnotes ++ OfPictures)
      .map(_.copy(files = Files))

  /** Pages of which most pieces are maps and what stands in them. */
  def maps(seed: Long, count: Int): Vector[PageCase] =
    val ofMaps = Vector.fill(8)(OfMaps).flatten
    pages(seed, count, WithFootnotes, Pieces ++ ofMaps ++ OfFootnotes ++ OfPictures)
      .map(_.copy(files = Files))

  /** Pages of which about half the pieces are indicators, places and what stands in them. */
  def indicators(seed: Long, count: Int): Vector[PageCase] =
    val ofIndicators = Vector.fill(4)(OfIndicators).flatten
    pages(seed, count, WithIndicators, Pieces ++ ofIndicators ++ OfFootnotes ++ OfPictures)
      .map(_.copy(files = Files))

  /** Pages of which most pieces are image maps and what stands in them. */
  def imageMaps(seed: Long, count: Int): Vector[PageCase] =
    val ofMaps = Vector.fill(4)(OfImageMaps).flatten
    val templates = WithFootnotes + (Nested -> NestedMap)
    pages(seed, count, templates, Pieces ++ ofMaps ++ OfFootnotes ++ OfPictures)
      .map(_.copy(files = Files))

  /** Pages of which about half the pieces are poems, their lines and what stands in them. */
  def poems(seed: Long, count: Int): Vector[PageCase] =
    val ofPoems = Vector.fill(5)(OfPoems).flatten
    pages(seed, count, WithFootnotes + PoemTemplate, Pieces ++ ofPoems ++ OfFootnotes ++ OfPictures)
      .map(_.copy(files = Files))

  /** Pages of which about half the pieces are timelines and what stands around them. */
  def timelines(seed: Long, count: Int): Vector[PageCase] =
    val ofTimelines = Vector.fill(6)(OfTimelines).flatten ++ OfPoems ++ OfFootnotes ++ OfPictures
    pages(seed, count, WithFootnotes + TimelineTemplate, Pieces ++ ofTimelines)
      .map(_.copy(files = Files))

  /** Pages of which about half the pieces are formulas and what stands around them. */
  def formulas(seed: Long, count: Int): Vector[PageCase] =
    val ofFormulas = Vector.fill(5)(OfFormulas).flatten ++ OfPoems ++ OfFootnotes ++ OfPictures
    pages(seed, count, WithFootnotes + FormulaTemplate, Pieces ++ ofFormulas)
      .map(_.copy(files = Files))

  /** Pages of which about half the pieces are codes and what stands around them. */
  def highlight(seed: Long, count: Int): Vector[PageCase] =
    val ofCode = Vector.fill(6)(OfCode).flatten ++ OfPoems ++ OfFootnotes ++ OfPictures
    pages(seed, count, WithFootnotes + CodeTemplate, Pieces ++ ofCode)
      .map(_.copy(files = Files))

  private val CodeTemplate =
    "Шаблон:Code" -> "{{#tag:syntaxhighlight|{{{1}}}|class={{{2|}}}}}<source inline>{{{1}}}</source>"

  /** In no language that has colours. */
  private val OfCode = Vector(
    "<syntaxhighlight>",
    "</syntaxhighlight>",
    "\n</syntaxhighlight>\n",
    "<syntaxhighlight/>",
    "<source inline>",
    "</source>",
    "<syntaxhighlight lang=\"nosuch\">\na\n\n b < c &amp; d\n</syntaxhighlight>",
    "<syntaxhighlight inline>a\nb</syntaxhighlight>",
    "<syntaxhighlight class=\"b c\" id=\"a b\" style=\"color:red\" line copy>a</syntaxhighlight>",
    "<syntaxhighlight enclose=\"none\" dir=\"rtl\" title=\"a\" data-a=\"b\">''a''</syntaxhighlight>",
    "<syntaxhighlight>* a\n# b\n|-\n== c ==</syntaxhighlight>\n",
    "{{Code|a}}",
    "{{Code|''a''\n* b|c}}",
    "{{Code|",
    "{{#tag:syntaxhighlight|a\n b}}",
    "{{#tag:syntaxhighlight|<nowiki><b>{{a}}</b></nowiki>}}",
    "{{#tag:source|",
    "<ref name=\"a\"><syntaxhighlight>a</syntaxhighlight></ref>"
  )

  private val TimelineTemplate = "Шаблон:Timeline" -> "<timeline>{{{1}}}</timeline>{{{1}}}"

  private val OfTimelines = Vector(
    "<timeline>",
    "</timeline>",
    "<timeline/>",
    "<timeline>a</timeline>",
    "<timeline>[[Є]]</timeline>",
    "<timeline a=\"b\">\nc\n</timeline>\n",
    "{{Timeline|a}}",
    "{{#tag:timeline|a}}",
    "{{#tag:timeline|{{{1}}}}}",
    "{{#tag:timeline|<nowiki>a</nowiki>}}",
    "<ref name=\"a\"><timeline>a</timeline></ref>",
    "{{Ref|<timeline>a</timeline>|a}}",
    "{{Ref|<timeline>b</timeline>|a}}",
    "<poem>a\n<timeline>b</timeline></poem>",
    "== <timeline>a</timeline> =="
  )

  private val FormulaTemplate = "Шаблон:Formula" -> "<math display=\"{{{2|}}}\">{{{1}}}</math>"

  private val OfFormulas = Vector(
    "<math>",
    "</math>",
    "<math/>",
    "<math>x</math>",
    "<math>\\frac{a}{b} < c</math>",
    "<math display=\"block\">x^2</math>",
    "<math>\\foo</math>",
    "<math>{</math>",
    "<chem>H2O</chem>",
    "<ce>A -> B</ce>",
    "{{Formula|x}}",
    "{{#tag:math|x_1}}",
    "{{#tag:math|<nowiki>x</nowiki>}}",
    "<ref name=\"a\"><math>x</math></ref>",
    "{{Ref|<math>x</math>|a}}",
    "{{Ref|<math>y</math>|a}}",
    "<poem>:a\n<math>b</math></poem>",
    "== <math>a</math> ==",
    "<span title=\"<math>a</math>\">b</span>",
    "[[Є|<math>a</math>]]"
  )

  private val PoemTemplate =
    "Шаблон:Poem" -> "<poem class=\"{{{2|}}}\">\n{{{1}}}\n:{{{2|b}}}\n</poem>"

  private val OfPoems = Vector(
    "<poem>",
    "<poem>\n",
    "</poem>",
    "\n</poem>",
    "\n</poem>\n",
    "<poem/>",
    "<poem></poem>",
    "<poem compact>",
    "<poem compact=\"\">\n",
    "<poem class=\"b c\">",
    "<poem class=\"poem b b\" id=\"a b\">\n",
    "<poem style=\"color:red\" title=\"a\" onclick=\"b\">",
    "<poem>\na\nb\n</poem>",
    "<poem>:a\n::b\n:::c</poem>",
    "{{Poem|a}}",
    "{{Poem|a\n\n  b|c}}",
    "{{Poem|",
    "{{#tag:poem|a\n:b}}",
    "{{#tag:poem|a\n----\nb|compact=1|class=c}}",
    "{{#tag:poem|",
    "}}",
    "}}",
    "\n:a",
    "\n::b\n",
    "\n:::",
    "\n  a",
    "\n    b",
    "\n----\n",
    "\n-----\n",
    "\n--------",
    "----",
    "\n",
    "\n",
    "\n\n",
    "\t",
    "<hr />",
    "<br />"
  )

  private val Nested = "Шаблон:Map"
  private val NestedMap =
    "{{#tag:imagemap|Файл:Small.jpg{{!}}{{{2|thumb}}}{{!}}{{{1|a}}}\nrect 1 1 20 20 [[Є]]}}"

  /** Maps with others in their captions. */
  private val OfNestedMaps = Vector(
    "{{Map|[[Є]] a}}",
    "{{Map|{{Map|[[Є]]}} b}}",
    "{{Map|{{Map|[[Немає|b]] [[Є]]|50px}} c}}",
    "{{Map|{{Map|{{Map|[[de:a|b]] a}}<ref>[[Є]]</ref>}}|frame}}",
    "{{Map|<div><b>a</div>[[Файл:Tall.png|thumb|[[Є]]]]b}}",
    "{{Map|<i>a {{Map|[[Є|''b]]}} c}}",
    "{{Map|&#128; &#xD; &#65 &copy &copy; {{Map}}|50px}}",
    "{{Map|",
    "{{Map|{{Map|",
    "|50px}}",
    "}}",
    "}}"
  )

  private val OfImageMaps: Vector[String] =
    val firsts =
      for
        name <- Vector("Example.jpg", "Small.jpg", "Flag.svg", "Tall.png", "Missing.jpg")
        options <- Vector(
          "",
          "|300px",
          "|thumb|a [[Є]] b",
          "|frame|''a'' [[Немає|<b>b</b>]]",
          "|50px|none|alt=a",
          "|frameless|a<ref>b</ref>&quot;",
          "|міні|ліворуч|[https://a.example c]",
          "|link=Є|a &lt; b",
          "|thumb=Small.jpg|a\u0338"
        )
      yield s"\nФайл:$name$options\n"
    val links = Vector(
      "[[Є]]",
      "[[Немає|a \"b\" <i>]]",
      "[https://a.example/?a=1&b c d]",
      "[//a.example]",
      "[[de:a|b]]",
      "[[#a b|]]",
      "[[Файл:Example.jpg]]",
      "[[Категорія:Є|c]]",
      "[[Спеціальна:Версія]]",
      "[[Медіа:Small.jpg|&quot;d&quot;]]"
    )
    val shapes = Vector(
      "default",
      "rect 0 0 100 50",
      "rect 10.5 1e2 20 1",
      "circle 50 50 9.5",
      "poly 1 2 3 4 5 6",
      "poly 1 -2 3 4"
    )
    val corners = Vector("desc none", "desc top-left", "desc внизу ліворуч", "# a", "")
    val good = links
      .zip(Iterator.continually(corners).flatten)
      .flatMap((link, corner) => shapes.map(shape => s"\n$shape $link\n$corner\n"))
    // One of these in a tag, and there is only its message.
    val bad = Vector("[javascript:a b]", "rect 0 0 9 9 [[a|b", "poly 1 2 3 [[Є]]", "desc a")
      ++ Vector("oval 1 2 [[Є]]", "rect 1 2 3 -4 [[Є]]", "circle 1 2 [[Є]]", "default [[<]]")
    val several = good.zip(good.drop(shapes.size + 1)).map((one, other) => s"$one$other") ++
      good ++ bad.map(line => s"\n$line\n")
    val whole = several
      .zip(Iterator.continually(firsts).flatten)
      .map((links, first) => s"<imagemap>$first$links</imagemap>")
    whole ++ whole ++ Vector.fill(6)(OfNestedMaps).flatten ++ good.take(
      shapes.size * 2
    ) ++ firsts ++
      Vector.fill(6)(Vector("<imagemap>", "</imagemap>")).flatten ++
      Vector("<imagemap/>", "{{#tag:imagemap|", "}}", "{{#tag:imagemap|{{{1}}}}}")

  private val WithIndicators = WithFootnotes
    ++ Vector(
      "Шаблон:Beside" -> "<indicator name=\"{{{2|a}}}\">{{{1|b}}}</indicator>",
      "Шаблон:Place" -> "{{#coordinates:{{{1|1}}}|{{{2|2}}}|{{{3|}}}}}"
    )

  private val OfIndicators: Vector[String] =
    val names = Vector("name=a", "name=\"b c\"", "name=0", "name=' '", "", "name=\"&lt;b>&quot;\"")
    val texts = Vector(
      "a",
      "",
      "[[Є]]",
      "[[Немає]] [[Є|b]]",
      "* a\n* b",
      "<b>x",
      "</div>",
      "a\n\nb",
      "<ref>c</ref>",
      "{{Beside|c}}",
      "{{#tag:indicator|d|name=e}}",
      "{{Place|3|4}}",
      "[[Категорія:Є]]",
      "https://a.example"
    )
    Vector.fill(6)(names.map(name => s"<indicator $name>")).flatten ++
      Vector.fill(24)("</indicator>") ++
      texts
        .zip(Iterator.continually(names).flatten)
        .map: (text, name) =>
          s"<indicator $name>$text</indicator>"
      ++ Vector(
        "{{Beside}}",
        "{{Beside|{{Bold|a}}|b}}",
        "{{Beside|<ref>a</ref>|c}}",
        "{{#tag:indicator|",
        "|name=b}}",
        "{{#coordinates:",
        "{{Place|1|2|primary}}",
        "{{Place|50|N|30}}",
        "{{Place|x}}",
        "<ref>{{Place}}{{Beside}}</ref>",
        "{{#coordinates:1|2|scale:5|name=''a''}}"
      )

  private val Titles = Vector(
    "[[Є]]",
    "[[Немає|''b'']]",
    "[https://a.example c]",
    "a\\n\\n* b",
    "<b>x",
    "<ref>b</ref>",
    "{{Bold|a}}",
    "&nbsp;",
    "a",
    "\\\"><i>",
    "{{lc:C}}"
  )

  private val OfMaps: Vector[String] =
    val point = "\"geometry\":{\"type\":\"Point\",\"coordinates\":[1.5,-2]}"
    val features = Titles
      .zip(Iterator.continually(Vector("-number", "-letter", "bar", "-number-a")).flatten)
      .map: (title, symbol) =>
        s"{\"type\":\"Feature\",$point,\"properties\":{\"title\":\"$title\",\"marker-symbol\":\"$symbol\"}}"
    val data = features ++ Vector(
      features.take(3).mkString("[", ",", "]"),
      features.takeRight(4).mkString("{\"type\":\"FeatureCollection\",\"features\":[", ",", ",]}"),
      "{\"type\":\"ExternalData\",\"service\":\"geomask\",\"ids\":\"Q1, Q2\"}",
      "{\"type\":\"Point\"}",
      "{",
      " "
    )
    val attributes = Vector(
      "",
      "latitude=50.45 longitude=30.52",
      "latitude=-1.5 longitude=2 zoom=7 lang=de",
      "text='a [[Є]] b'",
      "text=\"''a''\"",
      "zoom=x",
      "class=\"a\" text='&lt;b>x'",
      "text=''"
    )
    val frames =
      Vector("width=300 height=200", "width=100% height=9 frameless", "width=9 height=9 align=left")
    val opened = "maplink" +: frames.map(frame => s"mapframe $frame")
    val tags =
      for
        tag <- opened
        one <- attributes
        end <- Vector("/>", ">")
      yield s"<$tag $one$end"
    tags ++ Vector.fill(6)(data).flatten ++
      Vector.fill(24)(Vector("</maplink>", "</mapframe>")).flatten ++
      data.flatMap(one =>
        Vector(s"<maplink>$one</maplink>", s"<mapframe width=9 height=9>$one</mapframe>")
      )

  private val WithStyles = WithFootnotes
    ++ Vector(
      "Шаблон:S/a.css" -> ".a{color:red}\n.b>.c{margin:0 1px}",
      "Шаблон:S/b.css" -> "@media print{.a{display:none}}.d{bogus:1;color:<}",
      "Шаблон:S/c" -> "a",
      "Шаблон:Styled" -> "<templatestyles src=\"S/a.css\" /><div class=\"a\">{{{1|}}}</div>",
      "Шаблон:Boxed" ->
        "{{#tag:templatestyles||src=S/{{{1|b}}}.css|wrapper={{{2|}}}}}\n* {{{1}}}"
    )

  private val OfStyles =
    Vector("S/a.css", "S/b.css", "s/a.css", "Шаблон:S/a.css", "S/c", "S/none.css", "", "[")
      .flatMap(name => Vector(s"<templatestyles src=\"$name\"/>", s"<templatestyles src='$name'>"))
    ++ Vector(".x", "div.x", "a b", ".x{}", "[a=\"b\"]", "").map: wrapper =>
      s"<templatestyles src=S/a.css wrapper='$wrapper' />"
    ++ Vector.fill(8)("</templatestyles>")
      ++ Vector.fill(2)(Vector("{{Styled|a}}", "{{Styled}}", "{{Boxed}}", "{{Boxed|a|.x}}")).flatten

  private val Files: Map[FileName, FileFacts] = Vector(
    ("Example.jpg", "shared", 4000, 3000, "image/jpeg"),
    ("Small.jpg", "local", 100, 80, "image/jpeg"),
    ("Tall.png", "local", 600, 2400, "image/png"),
    ("Flag.svg", "shared", 900, 600, "image/svg+xml"),
    ("Map.svg", "shared", 1000, 500, "image/svg+xml")
  ).map: (name, repository, width, height, mime) =>
    val languages = if name == "Map.svg" then Set("uk", "de") else Set.empty[String]
    FileName(name) -> FileFacts(
      FileName(name),
      repository,
      width,
      height,
      mime,
      1000,
      0,
      None,
      languages
    )
  .toMap

  private val OfPictures =
    Vector("Example.jpg", "Small.jpg", "Tall.png", "Flag.svg", "Map.svg", "Missing.jpg")
      .flatMap(name => Vector(s"[[Файл:$name", s"[[File:$name|", s"[[Файл:$name|b]]"))
      ++ Vector("|міні", "|thumb", "|рамка", "|безрамки", "|мини", "|frameless", "|thumb=Small.jpg")
      ++ Vector("|міні=Flag.svg", "|праворуч", "|left", "|центр", "|без", "|none", "|top", "|під")
      ++ Vector("|100px", "|50пкс", "|x40px", "|200x50px", "|0px", "|5000px", "|px", "|межа")
      ++ Vector("|upright", "|зверхуправоруч=1.5", "|upright=0", "|upright=a", "|class=a b")
      ++ Vector("|alt=a", "|альт=''b'' <b>c</b>", "|alt=", "|link=", "|link=Є", "|посилання=a#b")
      ++ Vector("|link=https://a.example/b?c=1", "|link=http://", "|link=de:A", "|link=[[A]]")
      ++ Vector("|a [[Є]] b", "|[https://a.example c]", "|''a", "|'''b'''", "|<div>a</div>")
      ++ Vector("|a<ref>b</ref>", "|a\n\nb", "|\n* a", "|&quot;&lt;b", "|lang=de", "|border")
      ++ Vector.fill(24)("]]")
      ++ Vector("[[Медіа:Example.jpg]]", "[[Media:Missing.jpg|a]]", "[[Медіа:Flag.svg|''b'']]")
      ++ Vector("[[:Файл:Example.jpg]]")

  private val OfGalleries =
    Vector("Example.jpg", "Файл:Small.jpg", "Tall.png", "File:Flag.svg", "Map.svg", "Missing.jpg")
      .flatMap(name => Vector(s"\n$name", s"\n$name|", s"\n$name|a [[Є]]"))
      ++ Vector(
        "<gallery>",
        "<gallery>\n",
        "<gallery mode=packed>",
        "<gallery mode=\"packed-hover\">"
      )
      ++ Vector(
        "<gallery mode=nolines perrow=3>",
        "<gallery widths=200 heights=90px caption=\"a [[b]]\">"
      )
      ++ Vector("<gallery mode=slideshow showthumbnails class=\"a b\" style=\"color:red\">")
      ++ Vector("<gallery showfilename mode=packed-overlay heights=33>", "{{#tag:gallery|")
      ++ Vector(
        "|mode=packed}}",
        "|widths=50|caption=''c''}}",
        "\nde:A|b",
        "\nКатегорія:C|c",
        "\n%41%"
      )
      ++ Vector.fill(12)("\n</gallery>")

  private def pages(
      seed: Long,
      count: Int,
      templates: Map[String, String],
      pieces: Vector[String]
  ): Vector[PageCase] =
    val random = Random(seed)
    Vector.tabulate(count): n =>
      val length = 1 + random.nextInt(if random.nextInt(4) == 0 then 40 else 10)
      val text = Vector.fill(length)(one(random, if random.nextInt(3) == 0 then Texts else pieces))
      PageCase(s"random-${n + 1}", "Приклад", text.mkString, templates)

  private def one(random: Random, all: Vector[String]): String = all(random.nextInt(all.size))
