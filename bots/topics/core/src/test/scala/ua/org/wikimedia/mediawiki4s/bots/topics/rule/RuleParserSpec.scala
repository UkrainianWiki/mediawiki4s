package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Property
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId

class RuleParserSpec extends AnyFlatSpec with Matchers:

  private val Header = "# stop\n# reason: a test\n"
  private val Link = "?child mediawiki:isInCategory ?parent .\n"

  /** The line of the file that is the first after the header and the link. */
  private val Third = 4

  private def rule(pattern: String): Either[RuleError, Rule] =
    RuleParser.parse("a-rule", Header + Link + pattern)

  private def parsed(pattern: String): Rule =
    rule(pattern).fold(error => fail(error.toString), identity)

  private def refused(text: String): RuleError =
    RuleParser.parse("a-rule", text).fold(identity, found => fail(found.toString))

  private def refusedPattern(pattern: String): RuleError = refused(Header + Link + pattern)

  /** The pattern is refused at `line` with a message that holds `word`. */
  private def at(pattern: String, line: Option[Int], word: String): Unit =
    val error = refusedPattern(pattern)
    withClue(s"$pattern: ${error.message}\n") {
      error.rule shouldBe "a-rule"
      error.line shouldBe line
      error.message should include(word)
    }

  private def v(name: String): Term = Term.Variable(name)
  private def q(number: Long): Term = Term.Item(ItemId(number))
  private def of(name: String): Expr = Expr.Of(v(name))
  private def text(value: String): Expr = Expr.Of(Term.Text(value))
  private def number(value: Long): Expr = Expr.Of(Term.Number(value))

  private def step(predicate: Predicate): Path = Path.Step(predicate)
  private def direct(number: String): Predicate =
    Predicate.Direct(Property.parse(number).getOrElse(fail(number)))

  private val link: Clause = Clause.Triple(v("child"), step(Predicate.InCategory), v("parent"))

  private def topicPath(subject: String): Clause =
    Clause.Triple(
      v(subject),
      Path.Then(
        Path.Then(
          Path.Then(step(Predicate.About), step(direct("P301"))),
          step(direct("P31"))
        ),
        Path.Repeat(direct("P279"), 0)
      ),
      q(27096213)
    )

  "A rule" should "read the split rule of the design" in {
    val source = """# follow
                   |# reason: a split "X за Y" holds only parts of X
                   |?child mediawiki:isInCategory ?parent .
                   |?parent rdfs:label ?name .
                   |FILTER(CONTAINS(?name, " за "))
                   |""".stripMargin
    val found = RuleParser.parse("split-follow", source)
    found shouldBe Right(
      Rule(
        "split-follow",
        Direction.Follow,
        "a split \"X за Y\" holds only parts of X",
        Vector(
          link,
          Clause.Triple(v("parent"), step(Predicate.Label), v("name")),
          Clause.Filter(Test.Contains(of("name"), text(" за ")))
        ),
        source
      )
    )
    found.map(_.usesTopic) shouldBe Right(false)
    found.map(_.properties) shouldBe Right(Set.empty)
  }

  it should "read the place rule of the design" in {
    val source = """# stop
                   |# reason: a place has everything in it
                   |?child mediawiki:isInCategory ?parent .
                   |?child schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q27096213 .
                   |FILTER NOT EXISTS { ?topic schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q27096213 }
                   |""".stripMargin
    val found = RuleParser.parse("place-stop", source)
    found shouldBe Right(
      Rule(
        "place-stop",
        Direction.Stop,
        "a place has everything in it",
        Vector(
          link,
          topicPath("child"),
          Clause.Filter(Test.Not(Test.Exists(Vector(topicPath("topic")))))
        ),
        source
      )
    )
    found.map(_.usesTopic) shouldBe Right(true)
    found.map(_.properties) shouldBe Right(Set("P301", "P31", "P279"))
  }

  it should "read every test and expression" in {
    val found = parsed(
      """?parent rdfs:label ?p . ?child rdfs:label ?c . ?child mediawiki:pages ?n .
        |?parent mediawiki:subcategories ?s .
        |FILTER(STRSTARTS(?p, "a") || STRENDS(LCASE(?c), "b") && !REGEX(?c, "[0-9]"))
        |FILTER(STRLEN(SUBSTR(?p, 1)) + 1 > ?n - ?s && ?n >= 2 && ?n < 3 && ?n <= -1)
        |FILTER(SUBSTR(?p, 1, 2) = REPLACE(?c, "x+", "#") && STRBEFORE(?p, " ") != CONCAT(?c, " ", ?p))
        |""".stripMargin
    )
    val filters = found.where.collect { case Clause.Filter(test) => test }
    filters(0) shouldBe Test.Or(
      Test.Starts(of("p"), text("a")),
      Test.And(
        Test.Ends(Expr.Lower(of("c")), text("b")),
        Test.Not(Test.Regex(of("c"), "[0-9]"))
      )
    )
    filters(1) shouldBe Test.And(
      Test.And(
        Test.And(
          Test.Compare(
            Comparison.Greater,
            Expr.Plus(Expr.Length(Expr.Sub(of("p"), number(1), None)), number(1)),
            Expr.Minus(of("n"), of("s"))
          ),
          Test.Compare(Comparison.GreaterOrEqual, of("n"), number(2))
        ),
        Test.Compare(Comparison.Less, of("n"), number(3))
      ),
      Test.Compare(Comparison.LessOrEqual, of("n"), number(-1))
    )
    filters(2) shouldBe Test.And(
      Test.Compare(
        Comparison.Equal,
        Expr.Sub(of("p"), number(1), Some(number(2))),
        Expr.Replace(of("c"), "x+", "#")
      ),
      Test.Compare(
        Comparison.NotEqual,
        Expr.Before(of("p"), text(" ")),
        Expr.Concat(Vector(of("c"), text(" "), of("p")))
      )
    )
  }

  it should "read alternatives, one or more and constants as ends" in {
    val found = parsed(
      """?child schema:about/(wdt:P301|wdt:P971) ?o . ?o wdt:P279+ wd:Q101 . wd:Q102 wdt:P425 ?o .
        |?parent rdfs:label "Фізика" . ?parent mediawiki:pages 0 .""".stripMargin
    )
    found.where.drop(1) shouldBe Vector(
      Clause.Triple(
        v("child"),
        Path.Then(step(Predicate.About), Path.Or(step(direct("P301")), step(direct("P971")))),
        v("o")
      ),
      Clause.Triple(v("o"), Path.Repeat(direct("P279"), 1), q(101)),
      Clause.Triple(q(102), step(direct("P425")), v("o")),
      Clause.Triple(v("parent"), step(Predicate.Label), Term.Text("Фізика")),
      Clause.Triple(v("parent"), step(Predicate.Pages), Term.Number(0))
    )
  }

  it should "read NOT EXISTS three deep, joined by the outer names" in {
    val found = parsed(
      """?parent schema:about ?pi . ?child schema:about ?ci .
        |FILTER EXISTS { ?pi wdt:P971 ?a
        |  FILTER NOT EXISTS { ?ci wdt:P971 ?t . FILTER NOT EXISTS { ?t wdt:P31 ?a } } }""".stripMargin
    )
    found.properties shouldBe Set("P971", "P31")
  }

  it should "read every follow rule of the first rulebook" in {
    val labels = "?parent rdfs:label ?p . ?child rdfs:label ?c . "
    val head = "\" ((за|у|в|на|з|із|та|по|для|про|до|від) |[(]).*$\""
    val year = "\"[0-9]+(-ті|-х)?\""
    val patterns = Vector(
      "?parent rdfs:label ?p . FILTER(CONTAINS(?p, \" за \"))",
      s"$labels FILTER(CONTAINS(LCASE(?c), LCASE(?p)))",
      s"$labels FILTER(STRLEN(REPLACE(?p, $head, \"\")) > 4 && " +
        s"STRENDS(REPLACE(LCASE(?c), $head, \"\"), REPLACE(LCASE(?p), $head, \"\")))",
      s"$labels FILTER(STRLEN(?p) > 4 && !CONTAINS(?p, \" \") && " +
        "CONTAINS(CONCAT(\" \", LCASE(?c)), CONCAT(\" \", SUBSTR(LCASE(?p), 1, STRLEN(?p) - 2))))",
      "?parent schema:about/wdt:P4224 ?x . ?child schema:about/wdt:P4224 ?x .",
      "?parent schema:about ?pi . ?child schema:about ?ci . FILTER EXISTS { ?pi wdt:P971 ?a } " +
        "FILTER NOT EXISTS { ?pi wdt:P971 ?t . FILTER NOT EXISTS { ?ci wdt:P971 ?t } }",
      "?parent schema:about/wdt:P301 ?x . ?child schema:about/wdt:P971 ?x .",
      "?parent schema:about/wdt:P301 ?x . ?child schema:about/wdt:P301/wdt:P279 ?x .",
      "?parent schema:about/wdt:P301 ?f . ?child schema:about/(wdt:P301|wdt:P971) ?o . " +
        "?o wdt:P425 ?f .",
      s"$labels FILTER(REGEX(?p, \"[0-9]\") && REPLACE(?p, $year, \"#\") = REPLACE(?c, $year, \"#\"))",
      s"$labels FILTER(REGEX(?p, \"^[0-9]+ (в|у) \") && " +
        "STRBEFORE(?p, \" \") = STRBEFORE(?c, \" \"))",
      "?child schema:about/wdt:P31 wd:Q5 . FILTER NOT EXISTS { ?topic schema:about/wdt:P31 wd:Q5 }"
    )
    patterns.foreach(pattern => parsed(pattern))
  }

  it should "take comments in the header and in the pattern" in {
    val found = RuleParser.parse(
      "a-rule",
      s"\n# What it is for.\n# reason: a test\n#\n# stop\n$Link# follow\n# reason: another\n"
    )
    found.map(r => (r.direction, r.reason)) shouldBe Right((Direction.Stop, "a test"))
  }

  "A header" should "be refused without a direction or a reason" in {
    val none = refused(s"# reason: a test\n$Link")
    none.line shouldBe None
    none.message should include("# follow")
    val silent = refused(s"# stop\n$Link")
    silent.line shouldBe None
    silent.message should include("# reason")
    refused(s"# stop\n# reason:\n$Link").line shouldBe Some(2)
    refused(s"$Link# stop\n# reason: late\n").message should include("# follow")
  }

  it should "be refused when a line is there twice" in {
    val two = refused(s"# stop\n# reason: a test\n# follow\n$Link")
    two.line shouldBe Some(3)
    two.message should include("follow")
    refused(s"# stop\n# stop\n# reason: a test\n$Link").line shouldBe Some(2)
    refused(s"# stop\n# reason: a test\n# reason: b\n$Link").line shouldBe Some(3)
  }

  "A pattern" should "be refused with the line and the word of an element outside the language" in {
    at("OPTIONAL { ?child mediawiki:pages ?n }", Some(Third), "OPTIONAL")
    at(
      "\n{ ?child mediawiki:pages 1 } UNION { ?child mediawiki:pages 2 }",
      Some(Third + 1),
      "UNION"
    )
    at("# MINUS\nMINUS { ?child mediawiki:pages 1 }", Some(Third + 1), "MINUS")
    at("?child rdfs:label \"BIND\" .\nBIND(1 AS ?one)", Some(Third + 1), "BIND")
    at("BIND(1 AS ?child)", Some(Third), "BIND")
    at("VALUES ?n { 1 }", Some(Third), "VALUES")
    at("SERVICE <http://example.org/sparql> { ?child mediawiki:pages 1 }", Some(Third), "SERVICE")
    at("{ SELECT ?child WHERE { ?child mediawiki:pages 1 } }", Some(Third), "SELECT")
    at("GRAPH ?g { ?child mediawiki:pages 1 }", Some(Third), "GRAPH")
    at("{ ?child mediawiki:pages 1 }", None, "{")
    at("FILTER EXISTS { OPTIONAL { ?child mediawiki:pages 1 } }", Some(Third), "OPTIONAL")
    at("FILTER EXISTS { SELECT ?child WHERE { ?child mediawiki:pages 1 } }", Some(Third), "SELECT")
  }

  it should "be refused for an aggregate" in {
    at("?child mediawiki:pages ?n .\nFILTER(COUNT(?n) > 1)", Some(Third + 1), "COUNT")
    at("{ SELECT (COUNT(*) AS ?n) WHERE { ?a ?b ?c } }", Some(Third), "SELECT")
  }

  it should "be refused for a path outside the language" in {
    val about = "?child schema:about ?i .\n"
    at(about + "?i (wdt:P31/wdt:P279)* wd:Q5 .", Some(Third + 1), "*")
    at(about + "?i (wdt:P31|wdt:P279)+ wd:Q5 .", Some(Third + 1), "+")
    at("?child schema:about* ?i .", Some(Third), "*")
    at(about + "wd:Q5 ^wdt:P31 ?i .", Some(Third + 1), "^")
    at(about + "?i wdt:P279? wd:Q5 .", Some(Third + 1), "?")
    at(about + "?i !wdt:P279 wd:Q5 .", Some(Third + 1), "!")
    at(about + "?i wdt:P47 wd:Q5 .", Some(Third + 1), "wdt:P47")
    at(about + "?i wdt:P31/wdt:P47 wd:Q5 .", Some(Third + 1), "wdt:P47")
    at("?child a ?i .", None, "rdf-syntax")
    at("?child ?p ?parent .", Some(Third), "?p")
    at("?child rdfs:comment ?c .", Some(Third), "rdfs:comment")
  }

  it should "be refused for a term outside the language" in {
    at("?child schema:about [] .", None, "blank node")
    at("?child rdfs:label \"a\"@uk .", Some(Third), "language")
    at("?child mediawiki:pages 1.5 .", Some(Third), "1.5")
    at("?child mediawiki:pages 05 .", Some(Third), "05")
    at("?child schema:about wdt:P31 .", Some(Third), "wdt:P31")
    at("?child schema:about <http://example.org/Q5> .", Some(Third), "example.org")
  }

  it should "be refused for a function or operator that is not listed" in {
    val labelled = "?child rdfs:label ?c .\n"
    at(labelled + "FILTER(CONTAINS(UCASE(?c), \"A\"))", Some(Third + 1), "UCASE")
    at(labelled + "FILTER(BOUND(?c))", Some(Third + 1), "BOUND")
    at(labelled + "FILTER(?c IN (\"a\"))", Some(Third + 1), "IN")
    at(labelled + "FILTER(STRLEN(?c) * 2 > 1)", Some(Third + 1), "*")
    at(labelled + "FILTER(-STRLEN(?c) > 1)", Some(Third + 1), "-")
    at(labelled + "FILTER(FOO(?c))", Some(Third + 1), "FOO")
    at(labelled + "FILTER(<http://example.org/f>(?c))", Some(Third + 1), "example.org/f")
    at(labelled + "FILTER(REGEX(?c, \"a\", \"i\"))", Some(Third + 1), "LCASE")
    at(labelled + "FILTER(CONCAT() = ?c)", Some(Third + 1), "CONCAT")
    at(labelled + "FILTER(?c)", None, "?c")
    refusedPattern(labelled + "FILTER(\"some words\")").message should not include "some words"
    at(labelled + "FILTER(true)", Some(Third + 1), "true")
    at(labelled + "FILTER(CONTAINS(?c, \"a\") = true)", Some(Third + 1), "CONTAINS")
  }

  it should "be refused for a pattern java.util.regex does not compile, or too long" in {
    val labelled = "?child rdfs:label ?c .\n"
    at(labelled + "FILTER(REGEX(?c, \"(\"))", Some(Third + 1), "REGEX")
    at(labelled + "FILTER(REPLACE(?c, \"(\", \"\") = ?c)", Some(Third + 1), "REPLACE")
    val long = "a" * 201
    at(labelled + s"""FILTER(REGEX(?c, "$long"))""", Some(Third + 1), "REGEX")
    at(labelled + s"""FILTER(REPLACE(?c, "$long", "") = ?c)""", Some(Third + 1), "REPLACE")
    refusedPattern(labelled + s"""FILTER(REGEX(?c, "$long"))""").message should not include long
    parsed(labelled + s"""FILTER(REGEX(?c, "${"a" * 200}"))""")
    at(labelled + "FILTER(REGEX(?c, ?c))", Some(Third + 1), "REGEX")
    at(labelled + "FILTER(REPLACE(?c, \"x*\", \"\") = ?c)", Some(Third + 1), "REPLACE")
    at(labelled + "FILTER(REPLACE(?c, \"x\", \"$0\") = ?c)", Some(Third + 1), "REPLACE")
    at(labelled + "FILTER(REPLACE(?c, \"x\", \"\\\\\") = ?c)", Some(Third + 1), "REPLACE")
    at(labelled + "FILTER(REPLACE(?c, \"x\", ?c) = ?c)", Some(Third + 1), "REPLACE")
    at(labelled + "FILTER(REPLACE(?c, \"x\", \"\", \"i\") = ?c)", Some(Third + 1), "REPLACE")
  }

  it should "be refused for a pattern that repeats too often" in {
    // Each as it stands in the rule's file, a `\\\\` of SPARQL being one backslash of the pattern.
    Vector(
      "a{1001}",
      "a{0,1001}",
      "a{1001,}",
      "(?:(?:){2000000000}){2000000000}",
      "(?:(?:a{100}){100}){11}",
      "(b|a{1000}|b){101}",
      "(?:(?:a{1000})+){101}",
      "(?<name>a{1000}){101}",
      "[]](?:a{1000}){101}",
      "(?:[])]a{1000}){101}",
      "(?:[^])]a{1000}){101}",
      "\\\\d{1001}",
      "\\\\x{61}{1001}",
      "(?x)a{2 000}",
      "(?ix)a#{\\n{2 000}",
      "(?x)a b",
      "(?i)a(?s-m)(?mx:b c)",
      // The blank hides the quantifiers of groups that may match nothing.
      "(?x)" + "() ?" * 22
    ).foreach { pattern =>
      withClue(pattern) {
        at(Labelled + s"""FILTER(REGEX(?c, "$pattern"))""", Some(Third + 1), "REGEX")
      }
    }
    at(replacing("a{1001}"), Some(Third + 1), "REPLACE")
  }

  it should "be refused for a pattern with many parts that may match nothing" in {
    // They are tried in every combination, which reads no character.
    Vector(
      "()?" * 22,
      "(|)" * 24,
      "(?:$|^|)" * 22,
      "\\\\b?" * 22,
      "\\\\b{g}?" * 22,
      "(?:a?)?" * 22,
      "(?<n>)" + "\\\\1?" * 22,
      "(?:(?i)|)" * 21,
      "(?:(?=a)|)" * 19,
      "(||||||||||)" * 8,
      "(?:(?:){100}){1000}"
    ).foreach { pattern =>
      withClue(pattern) {
        at(Labelled + s"""FILTER(REGEX(?c, "${pattern}a"))""", Some(Third + 1), "REGEX")
      }
    }
    at(replacing("()?" * 22 + "a"), Some(Third + 1), "REPLACE")
    at(replacing("(){200000000}" * 12 + "a"), Some(Third + 1), "REPLACE")
  }

  it should "take one with a few of them, and any number that read a character" in {
    Vector(
      "(?:a?)?(|b)()?c",
      "(a|b)?" * 22,
      "(?:[0-9]?){4}",
      "a?" * 40,
      "\\\\ba\\\\b|" * 15 + "b"
    ).foreach { pattern =>
      withClue(pattern)(parsed(Labelled + s"""FILTER(REGEX(?c, "$pattern"))"""))
    }
  }

  it should "take a pattern that repeats less, and what only looks like a count" in {
    Vector(
      "a{1000}b{1000}",
      "(?:a{100}){1000}",
      "(?:a{1000}|b{1000}){100}",
      "[{2000}]",
      "[a[{2000}]{2000}]",
      "\\\\{2000}",
      "\\\\x{1F600}",
      "\\\\Qa{2000}\\\\E",
      "(?i-x)a b[(?x)]"
    ).foreach { pattern =>
      withClue(pattern)(parsed(Labelled + s"""FILTER(REGEX(?c, "$pattern"))"""))
    }
  }

  it should "be refused without the link" in {
    val error = refused(s"$Header?child rdfs:label ?c .")
    error.line shouldBe None
    error.message should include("?child mediawiki:isInCategory ?parent")
    refused(s"$Header?parent mediawiki:isInCategory ?child .").message should include("?child")
    refused(s"${Header}FILTER EXISTS { $Link }").message should include("?child")
  }

  it should "be refused for a variable that nothing joins" in {
    at("?a wdt:P31 ?b .", Some(Third), "?a")
    at("FILTER EXISTS { ?a wdt:P31 wd:Q5 }", Some(Third), "?a")
    at(
      "?child schema:about ?i .\nFILTER NOT EXISTS { ?i wdt:P31 ?k . ?a wdt:P31 ?b }",
      Some(Third + 1),
      "?a"
    )
    parsed("?a wdt:P31 ?b . ?b wdt:P279 ?i . ?child schema:about ?i .")
    parsed("?topic schema:about ?t . ?t wdt:P31 wd:Q5 .")
  }

  it should "be refused for a filter on a variable no triple binds" in {
    at("FILTER(?x = ?child)", Some(Third), "?x")
    at("FILTER EXISTS { ?child schema:about ?i }\nFILTER(?i = wd:Q5)", None, "?i")
    at(
      "FILTER EXISTS { ?child schema:about ?i }\nFILTER EXISTS { FILTER(?i = wd:Q5) }",
      None,
      "?i"
    )
    parsed("FILTER(?topic != ?parent)")
    parsed("FILTER(?i = wd:Q5) ?child schema:about ?i .")
    parsed("?child schema:about ?i . FILTER EXISTS { FILTER(?i = wd:Q5) }")
  }

  it should "be refused when a variable or a constant is of two kinds" in {
    at("?child schema:about ?child .", None, "?child")
    at("?child rdfs:label ?l .\n?l wdt:P31 wd:Q5 .", None, "?l")
    at("?topic wdt:P31 wd:Q5 .", Some(Third), "?topic")
    at("?child rdfs:label wd:Q5 .", Some(Third), "item")
    at("?child mediawiki:pages \"1\" .", Some(Third), "text")
    at("wd:Q5 mediawiki:isInCategory ?parent .", Some(Third), "item")
    at("?child rdfs:label/wdt:P31 wd:Q5 .", Some(Third), "wdt:P31")
    at("?child (rdfs:label|schema:about) ?x .", Some(Third), "|")
  }

  it should "be refused when an expression mixes kinds" in {
    val facts = "?child rdfs:label ?c . ?child schema:about ?i . ?child mediawiki:pages ?n .\n"
    val line = Some(Third + 1)
    at(facts + "FILTER(?c = ?n)", line, "?n")
    at(facts + "FILTER(?i != ?child)", line, "?child")
    at(facts + "FILTER(?c < \"a\")", line, "<")
    at(facts + "FILTER(?i >= ?i)", line, ">=")
    at(facts + "FILTER(CONTAINS(?n, \"1\"))", line, "CONTAINS")
    at(facts + "FILTER(STRSTARTS(?c, ?i))", line, "?i")
    at(facts + "FILTER(STRLEN(?n) > 1)", line, "STRLEN")
    at(facts + "FILTER(LCASE(?i) = ?c)", line, "LCASE")
    at(facts + "FILTER(SUBSTR(?c, ?c) = ?c)", line, "SUBSTR")
    at(facts + "FILTER(?n + ?c > 1)", line, "?c")
    at(facts + "FILTER(CONCAT(?c, 1) = ?c)", line, "CONCAT")
    at(facts + "FILTER(REGEX(?i, \"a\"))", line, "REGEX")
    at(facts + "FILTER(REPLACE(?n, \"a\", \"\") = ?c)", line, "REPLACE")
    at(facts + "FILTER(STRBEFORE(?c, 1) = ?c)", line, "STRBEFORE")
    parsed(facts + "FILTER(?child != ?parent && ?i = wd:Q5 && ?c != \"a\" && ?n = 1)")
  }

  it should "be refused when EXISTS is four deep" in {
    val four = "FILTER EXISTS { " * 4 + "?child mediawiki:pages 1" + " }" * 4
    at(four, Some(Third), "EXISTS")
  }

  it should "be refused when more follows its closing brace" in {
    Vector("LIMIT 1", "OFFSET 1", "ORDER BY ?child", "GROUP BY ?parent ?child", "VALUES ?n { 1 }")
      .foreach { modifier =>
        val error = refusedPattern(s"} $modifier #")
        error.message should not be empty
      }
    at("} LIMIT 1", Some(Third), "not SPARQL")
    at("} VALUES ?child { wd:Q5 } #", Some(Third), "not SPARQL")
  }

  it should "be refused as not SPARQL with its line and one word" in {
    at("?child rdfs:label .", Some(Third), "not SPARQL")
    at("\n?child mediawiki:pages wd: wd: wd: .", Some(Third + 1), "not SPARQL")
    at("PREFIX x: <http://example.org/>", Some(Third), "PREFIX")
    val error = refusedPattern("?child rdfs:label \"a long text that does not end .")
    error.line shouldBe Some(Third)
    error.message should not include "does not end"
  }

  it should "be refused when only the guard stops what follows its closing brace" in {
    Vector(
      "} VALUES ?child {" -> "VALUES",
      "} ORDER BY NOT EXISTS { ?child mediawiki:pages 1" -> "ORDER",
      "} LIMIT 5 VALUES ?x { 1" -> "LIMIT"
    ).foreach { (pattern, word) =>
      at(pattern, Some(Third), s"`$word` after a closing brace")
    }
  }

  private val Labelled = "?child rdfs:label ?c .\n"

  private def replacing(pattern: String): String =
    Labelled + s"""FILTER(REPLACE(?c, "$pattern", "") = ?c)"""

  it should "be refused for a REPLACE pattern that can match nothing inside a text" in {
    // Each as it stands in the rule's file, a `\\` of SPARQL being one backslash of the pattern.
    Vector(
      "(?=a)",
      "n|(?=a)",
      "n(?!a)",
      "(?<=a)n",
      "(?<!a)n",
      "\\\\b",
      "a|\\\\B",
      "\\\\Ga",
      "(?m)^a",
      "(?i)a",
      "(?-i)a",
      "(?m:^a)",
      "[a](?=b)",
      "\\\\[(?=a)",
      "(?>$|())\\\\1",
      "(?>^|())\\\\1",
      "(?:$|())?+\\\\1",
      "(a)\\\\1",
      "(?<name>a)\\\\k<name>"
    ).foreach(pattern => at(replacing(pattern), Some(Third + 1), "REPLACE"))
  }

  it should "take in REPLACE what only looks like such a construct, and in REGEX all of them" in {
    Vector(
      "a\\\\\\\\b",
      "[(?=]",
      "[\\\\](?=]",
      "[a[(?!]]",
      "\\\\Q(?=\\\\E",
      "\\\\(\\\\?=",
      "(?:a)",
      "(?<name>a)",
      "(?>a)",
      "(a)\\\\\\\\1",
      "\\\\Q\\\\1\\\\E"
    ).foreach(pattern => parsed(replacing(pattern)))
    Vector("(?=a)", "\\\\ba", "(?i)a", "(a)\\\\1").foreach { pattern =>
      parsed(Labelled + s"""FILTER(REGEX(?c, "$pattern"))""")
    }
  }

  it should "read a `]` that stands first in a class as one of its characters" in {
    Vector("[](?=]", "[^](?=]", "[a[](?=]]", "[\\\\Q\\\\E](?=]").foreach { pattern =>
      withClue(pattern)(parsed(replacing(pattern)))
    }
    Vector("[]](?=a)", "[^]](?=a)", "[a](?=]a)").foreach { pattern =>
      at(replacing(pattern), Some(Third + 1), "REPLACE")
    }
  }

  it should "be refused at its line also for a whole IRI and a text with escapes" in {
    val rdfs = "http://www.w3.org/2000/01/rdf-schema#"
    at(s"?child <${rdfs}comment> ?c .", Some(Third), "rdfs:comment")
    at(s"?child <${rdfs}label> wd:Q5 .", Some(Third), "item")
    at("?child schema:about <http://www.wikidata.org/entity/L5> .", Some(Third), "wd:L5")
    at(
      "?child schema:about ?i .\n?i <http://www.wikidata.org/prop/direct/P47> wd:Q5 .",
      Some(Third + 1),
      "wdt:P47"
    )
    at("?child mediawiki:pages \"a\\tb\\\"c\\\\\" .", Some(Third), "text")
    at(s"?child <${rdfs}comment> ?a .\n?child rdfs:comment ?b .", Some(Third), "rdfs:comment")
  }

  it should "be refused for a typed literal" in {
    val xsd = "http://www.w3.org/2001/XMLSchema#"
    at(s"""?child mediawiki:pages "5"^^<${xsd}integer> .""", Some(Third), "^^")
    at(Labelled + s"""FILTER(?c = "a"^^<${xsd}string>)""", Some(Third + 1), "^^")
    at("?child mediawiki:pages \"5\"\\u005E\\u005E<" + xsd + "integer> .", Some(Third), "\\u")
    parsed(Labelled + "# ^^\nFILTER(?c = \"^^\")")
    // An escape would end a comment or a string for Jena.
    at("# \\u000A OPTIONAL { ?child mediawiki:pages 1 }", Some(Third), "\\u")
    at(Labelled + "FILTER(?c = \"\\u0022\")", Some(Third + 1), "\\u")
  }

  it should "be refused for an empty EXISTS" in {
    at("FILTER EXISTS { }", Some(Third), "EXISTS")
    at("FILTER NOT EXISTS {\n}", Some(Third), "EXISTS")
  }

  it should "name a relative IRI as it is written, never as it resolves" in {
    Vector(
      "?child schema:about <Q5> .",
      "?child <about> ?i .",
      "?child schema:about <> .",
      "?child schema:about <http:Q5> .",
      "?child schema:about <http:/Q5> .",
      "?child <https:Q5> ?i .",
      "?child schema:about <HTTP:Q5> ."
    )
      .foreach { pattern =>
        val error = refusedPattern(pattern)
        error.line shouldBe Some(Third)
        error.message should include("relative")
        error.message should not include "file:"
        error.message should not include "rule.invalid"
        error.message should not include System.getProperty("user.dir")
      }
    at("?child schema:about <Q5> .", Some(Third), "`<Q5>`")
    at(Labelled + "FILTER(<f>(?c))", Some(Third + 1), "`<f>`")
  }

  it should "cut a long IRI in a message" in {
    val long = "http://example.org/" + "a" * 100
    val error = refusedPattern(s"?child schema:about <$long> .")
    error.line shouldBe Some(Third)
    error.message should include("example.org")
    error.message should not include long
    refusedPattern(s"?child <$long> ?i .").message should not include long
    refusedPattern(Labelled + s"FILTER(<$long>(?c))").message should not include long
  }

  it should "be refused for a number of more than nine digits" in {
    at("?child mediawiki:pages 1234567890 .", Some(Third), "nine digits")
    at("?child mediawiki:pages 99999999999999999999 .", Some(Third), "nine digits")
    at("?child mediawiki:pages ?n . FILTER(?n < -1000000000)", Some(Third), "nine digits")
    parsed("?child mediawiki:pages ?n . FILTER(?n < -999999999 || ?n = 999999999)")
  }

  it should "be refused for a start of SUBSTR below 1 or computed" in {
    at(Labelled + "FILTER(SUBSTR(?c, 0) = ?c)", Some(Third + 1), "SUBSTR")
    at(Labelled + "FILTER(SUBSTR(?c, -1, 2) = ?c)", Some(Third + 1), "SUBSTR")
    at(Labelled + "FILTER(SUBSTR(?c, 1 - 2) = ?c)", Some(Third + 1), "SUBSTR")
    at(Labelled + "FILTER(SUBSTR(?c, STRLEN(?c) - 2) = ?c)", Some(Third + 1), "SUBSTR")
    at(Labelled + "FILTER(SUBSTR(?c, STRLEN(?c), 1) = ?c)", Some(Third + 1), "SUBSTR")
    parsed(Labelled + "FILTER(SUBSTR(?c, 1, 0) = SUBSTR(?c, 1 + 2, STRLEN(?c) - 2))")
  }

  it should "be refused when the file is over 10,000 characters" in {
    val start = Header + Link + "#"
    val longest = start + "a" * (10000 - start.length)
    RuleParser.parse("a-rule", longest).isRight shouldBe true
    val error = refused(longest + "a")
    error.line shouldBe None
    error.message should include("10,000")
  }

  it should "be refused when an expression or a path is over 100 operators deep" in {
    def chain(part: String, joiner: String, parts: Int): String =
      Vector.fill(parts)(part).mkString(joiner)
    parsed(s"FILTER(${chain("1=1", "&&", 99)})")
    at(s"FILTER(${chain("1=1", "&&", 101)})", None, "100 operators deep")
    val path = "?child schema:about ?i . ?i "
    parsed(path + chain("wdt:P31", "/", 100) + " ?j .")
    at(path + chain("wdt:P31", "/", 101) + " ?j .", None, "100 operators deep")
  }

  it should "read or refuse, without crashing, the deepest that 10,000 characters hold" in {
    def filled(start: String, part: String, end: String): String =
      val room = 10000 - (Header + Link + start + end).length
      Header + Link + start + part * (room / part.length) + end
    Vector(
      filled("FILTER(1=1", "&&1=1", ")"),
      filled("FILTER(1=1", "||1=1", ")"),
      filled("?child mediawiki:pages ?n . FILTER(?n=1", "+1", ")"),
      filled("FILTER(", "!", "(1=1))"),
      filled("?child schema:about ?i . ?i wdt:P31", "/wdt:P31", " ?j ."),
      filled("?child schema:about ?i . ?i wdt:P31", "|wdt:P31", " ?j ."),
      filled("FILTER(", "(", "1=1"),
      filled("?child schema:about ?i . ?i ", "(", "wdt:P31")
    ).zipWithIndex.foreach { (text, at) =>
      withClue(s"case $at: ") {
        noException should be thrownBy RuleParser.parse("a-rule", text)
      }
    }
  }

  it should "name NOT IN as it is written" in {
    at(Labelled + "FILTER(?c NOT IN (\"a\"))", Some(Third + 1), "`NOT IN`")
  }

  it should "give a text of a wrong kind its line" in {
    at("?child mediawiki:pages 1 .\n?child schema:about \"a\" .", Some(Third + 1), "a text")
    at(Labelled + "FILTER(\"some words\")", Some(Third + 1), "a text")
  }

  it should "read a file with CRLF line ends" in {
    val source = "# stop\r\n# reason: a test\r\n?child mediawiki:isInCategory ?parent .\r\n"
    val found = RuleParser.parse("a-rule", source)
    found.map(r => (r.direction, r.reason, r.where)) shouldBe
      Right((Direction.Stop, "a test", Vector(link)))
    refused(source + "OPTIONAL { ?child mediawiki:pages 1 }\r\n").line shouldBe Some(Third)
  }

  it should "take a long string with a # in it for a string" in {
    val found = parsed("?child rdfs:label '''#\n# ^^''' .")
    found.where.last shouldBe Clause.Triple(v("child"), step(Predicate.Label), Term.Text("#\n# ^^"))
  }

  it should "read lists with ; and ," in {
    parsed("?child schema:about ?i ; mediawiki:pages 1 . ?i wdt:P31 wd:Q5 , wd:Q6 .").where
      .drop(1) shouldBe Vector(
      Clause.Triple(v("child"), step(Predicate.About), v("i")),
      Clause.Triple(v("child"), step(Predicate.Pages), Term.Number(1)),
      Clause.Triple(v("i"), step(direct("P31")), q(5)),
      Clause.Triple(v("i"), step(direct("P31")), q(6))
    )
  }

  it should "read || with EXISTS and a number written against its sign" in {
    val found = parsed(
      "?child mediawiki:pages ?n . FILTER(?n -1 > 0 || EXISTS { ?child schema:about wd:Q5 })"
    )
    found.where.last shouldBe Clause.Filter(
      Test.Or(
        Test.Compare(Comparison.Greater, Expr.Minus(of("n"), number(1)), number(0)),
        Test.Exists(Vector(Clause.Triple(v("child"), step(Predicate.About), q(5))))
      )
    )
  }

  it should "be refused without crashing when a brace is left open" in {
    refusedPattern("FILTER EXISTS { ?child mediawiki:pages 1").line shouldBe Some(Third)
  }
