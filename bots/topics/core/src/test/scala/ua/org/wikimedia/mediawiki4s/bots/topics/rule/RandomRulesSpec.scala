package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import scala.collection.mutable
import scala.concurrent.duration.*
import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Runs rules made at random on made-up wikis in this engine and in Jena's.
  *
  * `MEDIAWIKI4S_RANDOM_RULES` in the environment asks for another number of rules, and
  * `MEDIAWIKI4S_RANDOM_SEED` for others.
  */
class RandomRulesSpec extends AnyFlatSpec with Matchers with ComparedWithJena:

  private def set(variable: String, otherwise: Long): Long =
    sys.env.get(variable).fold(otherwise)(_.toLong)

  private val seed = set("MEDIAWIKI4S_RANDOM_SEED", 20261224L)
  private val rules = set("MEDIAWIKI4S_RANDOM_RULES", 400L).toInt

  private val Wikis = 12
  private val WikisForRule = 5

  /** Jena's order of the clauses is a slow one for a few rules: they are passed over. */
  private val Patience = 2.seconds

  /** How one rule on one wiki went. */
  private enum Outcome:
    case TooSlow
    // The rule selected no link, or all of them.
    case Plain
    case Telling

  "The engine" should "select what Jena selects, for rules made at random" in {
    val random = Random(seed)
    val written = RandomRule(random)
    val wikis = Vector.fill(Wikis)(made(random, Vector.empty)).map { wiki =>
      val facts = wiki.facts
      (wiki, facts, RuleEngine(facts), jenaGraph(wiki))
    }
    val apart = mutable.Set.empty[String]
    // What the parser refuses, such as a filter on a variable of no triple, is no rule.
    val outcomes = Iterator
      .from(1)
      .map(at => s"random-${at.toString}" -> written.text())
      .filter((name, text) => RuleParser.parse(name, text).isRight)
      .take(rules)
      .map((name, text) => compared(name, text))
      .flatMap { asked =>
        val parts = Parts(asked.rule)
        if parts.topic.nonEmpty && !Clause.variables(parts.link).contains(RuleVocabulary.Topic) then
          apart += asked.rule.name
        random.shuffle(wikis).take(WikisForRule).map { (wiki, facts, engine, inJena) =>
          val topic =
            Option.when(asked.rule.usesTopic && random.nextInt(4) > 0)(random.nextInt(Categories))
          jena(inJena, asked, topic, Patience).fold(Outcome.TooSlow) { there =>
            if ours(engine, facts, asked.rule, topic) != there then
              withClue(s"seed ${seed.toString}\n")(differs(wiki, asked, topic))
            else if there.isEmpty || there.size == wiki.links.length then Outcome.Plain
            else Outcome.Telling
          }
        }
      }
      .toVector
    val counts = outcomes.groupMapReduce(identity)(_ => 1)(_ + _).withDefaultValue(0)
    info(s"seed ${seed.toString}: ${counts.toString}, in two parts: ${apart.size.toString}")
    apart.size should be > rules / 50
    outcomes should have size rules.toLong * WikisForRule
    counts(Outcome.TooSlow) should be < outcomes.size / 10
    counts(Outcome.Telling) should be > outcomes.size / 10
  }

/** Writes rules at random, most of which the parser takes. */
private final class RandomRule(random: Random):

  private val Categories = Vector("?child", "?parent", "?topic", "?x", "?y")
  private val Items = Vector("?i", "?j", "?k")
  private val Numbers = Vector("?n", "?m")
  private val Texts = Vector("?c", "?p", "?l")

  private val Repeated = Vector("P279", "P279", "P301", "P971", "P31")
  private val Properties = Vector("P31", "P279", "P301", "P971", "P4224", "P425")
  private val Constants = Vector.range(1, 34) ++ Vector(1, 2, 3, 4, 5, 16521, 43229)

  private val Words = Vector(
    "Музика",
    "Фізика за країною",
    "1990",
    " ",
    "",
    "зик",
    "а",
    "М",
    "у",
    "\uD834\uDD1E",
    "19",
    "ABC"
  )
  private val Patterns =
    Vector("[0-9]+", "[а-я]+", "(у|за) ", "[^ ]", ".$", "^.", "А|М", "(?>[а-я]+) ")

  private val Up = "mediawiki:isInCategory"
  private val DeepestExists = 3

  private def one[A](from: Vector[A]): A = from(random.nextInt(from.length))
  private def chance(percent: Int): Boolean = random.nextInt(100) < percent

  /** One of `parts`, each written only when it is chosen; one given twice comes twice as often. */
  private def oneOf(parts: (() => String)*): String = parts(random.nextInt(parts.length))()

  def text(): String =
    s"# stop\n# reason: a test\n?child mediawiki:isInCategory ?parent .\n${group(0)}"

  /** The clauses of the pattern, or of an `EXISTS` that is `within` others. */
  private def group(within: Int): String =
    val triples = Vector.fill(1 + random.nextInt(if within == 0 then 4 else 3))(triple())
    val filters = Vector.fill(random.nextInt(3))(s"FILTER(${test(2, within)})")
    random.shuffle(triples ++ filters).mkString("\n")

  private def item(): String = s"wd:Q${one(Constants).toString}"
  private def itemOr(percent: Int): String = if chance(percent) then item() else one(Items)
  private def quoted(): String = s"\"${one(Words)}\""

  private def triple(): String =
    val category = one(Categories)
    val before = if chance(20) then s"${up()}/" else ""
    def link() = s"$category ${up()} ${one(Categories)} ."
    def about() =
      val after = if chance(60) then s"/${path(2)}" else ""
      s"$category ${before}schema:about$after ${itemOr(35)} ."
    def statement() = s"${itemOr(15)} ${path(2)} ${itemOr(25)} ."
    def count() =
      val value = if chance(25) then random.nextInt(4).toString else one(Numbers)
      s"$category ${before}mediawiki:${one(Vector("pages", "subcategories"))} $value ."
    def label() =
      s"$category ${before}rdfs:label ${if chance(15) then quoted() else one(Texts)} ."
    oneOf(link, link, about, about, about, statement, statement, count, label, label, label, label)

  private def up(): String = one(Vector(Up, Up, s"$Up/$Up", s"($Up|$Up/$Up)"))

  /** A path between items, at most `depth` operators deep. */
  private def path(depth: Int): String =
    def step() = s"wdt:${one(Properties)}"
    def star() = s"wdt:${one(Repeated)}*"
    def plus() = s"wdt:${one(Repeated)}+"
    def both() = s"${path(depth - 1)}/${path(depth - 1)}"
    def either() = s"(${path(depth - 1)}|${path(depth - 1)})"
    if depth <= 0 then oneOf(step, step, step, star, plus)
    else oneOf(step, step, step, star, plus, both, both, either)

  private def number(depth: Int): String =
    def variable() = one(Numbers)
    def length() = s"STRLEN(${string(depth - 1)})"
    def constant() = (random.nextInt(14) - 3).toString
    def less() = s"(${number(depth - 1)} - ${number(depth - 1)})"
    def more() = s"(${number(depth - 1)} + ${number(depth - 1)})"
    if depth <= 0 then oneOf(variable, length, constant)
    else oneOf(variable, length, constant, less, less, more)

  private def string(depth: Int): String =
    def inner() = string(depth - 1)
    def variable() = one(Texts)
    def lower() = s"LCASE(${inner()})"
    def part() =
      val length = if chance(60) then s", ${number(depth - 1)}" else ""
      s"SUBSTR(${inner()}, ${(1 + random.nextInt(5)).toString}$length)"
    def replaced() =
      s"REPLACE(${inner()}, \"${one(Patterns)}\", \"${one(Vector("", "-", "xx"))}\")"
    def before() = s"STRBEFORE(${inner()}, ${inner()})"
    def joined() = s"CONCAT(${inner()}, ${inner()})"
    if depth <= 0 then oneOf(variable, variable, variable, quoted)
    else oneOf(variable, variable, variable, quoted, lower, part, replaced, before, joined)

  private def test(depth: Int, within: Int): String =
    def inner() = test(depth - 1, within)
    def equal() = one(Vector("=", "!="))
    def categories() = s"${one(Categories)} ${equal()} ${one(Categories)}"
    def items() = s"${one(Items)} ${equal()} ${itemOr(50)}"
    def numbers() = s"${number(2)} ${one(Comparison.values.toVector).sign} ${number(1)}"
    def strings() = s"${string(2)} ${equal()} ${string(1)}"
    def regex() = s"REGEX(${string(1)}, \"${one(Patterns)}\")"
    def holds() =
      s"${one(Vector("CONTAINS", "STRSTARTS", "STRENDS"))}(${string(1)}, ${string(1)})"
    def and() = s"(${inner()} && ${inner()})"
    def or() = s"(${inner()} || ${inner()})"
    def not() = s"!(${inner()})"
    def exists() =
      if within >= DeepestExists then categories()
      else s"(${one(Vector("EXISTS", "NOT EXISTS"))} { ${group(within + 1)} })"
    val plain =
      Vector[() => String](categories, items, numbers, numbers, strings, regex, holds, holds)
    val nested = Vector[() => String](and, or, not, exists, exists, exists)
    oneOf((if depth <= 0 then plain else plain ++ nested)*)
