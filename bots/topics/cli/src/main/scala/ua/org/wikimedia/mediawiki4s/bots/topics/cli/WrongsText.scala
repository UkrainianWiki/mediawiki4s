package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.Shown
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.*
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Property
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Judges, WhyWrong}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, ItemId}

/** What `wrongs` prints. */
private[cli] object WrongsText:

  /** How many links below the marked one are named. */
  private val LowerShown = 3

  def unjudged(topic: String): Vector[String] = Vector(
    s"$topic has no judge, so nothing is said of it: Wikidata and the other wikis together must " +
      s"judge ${Judges.Fewest.toString} articles for a topic, and at least one must belong to it"
  )

  /** The lines about what was found for `topic`, of which at most `most` findings were asked for.
    */
  def apply(names: Names, topic: CategoryNode, wrongs: Wrongs, most: Int): Vector[String] =
    Telling(names, topic, wrongs, most).lines

  private final class Telling(names: Names, topic: CategoryNode, wrongs: Wrongs, most: Int):

    private val title = names.title(topic)
    private val item: ItemId => String = names.items(
      wrongs.findings
        .flatMap(_.examples)
        .collect { case WrongArticle(_, WhyWrong.Elsewhere(_, why)) => why }
        .flatMap(_.items)
        .toSet
    )

    def lines: Vector[String] =
      (answer +: toDiscuss.toVector) ++ legend ++ Findings.numbered(wrongs.findings.map(finding)) ++
        Findings
          .more(
            wrongs.further,
            "link",
            s" would take clearly wrong articles away${Findings.ByMost}"
          )
          .toVector
          .flatMap(Vector("", _)) ++ silent ++ unmarked

    private def answer: String =
      val all = s"$title: ${Words.counted(wrongs.whole, "article")} of its list, the undecided " +
        "ones too, " + (if wrongs.whole == 1 then "is" else "are") + " clearly wrong"
      val gone = wrongs.whole - wrongs.left
      if wrongs.findings.isEmpty then s"$all; no single link brings any of them"
      else
        s"$all; stopping ${these(wrongs.findings.size)} takes ${Words.number(gone)} " +
          s"(${Words.percent(gone, wrongs.whole)}) of them away and leaves ${Words.number(wrongs.left)}"

    private def toDiscuss: Option[String] =
      Option.when(wrongs.toDiscuss > 0) {
        val (article, are) =
          if wrongs.toDiscuss == 1 then ("article", "is") else ("articles", "are")
        val them = if wrongs.toDiscuss == 1 then "it is" else "they are"
        s"${Words.number(wrongs.toDiscuss)} further clearly wrong $article $are left out, since " +
          s"$them behind links to discuss"
      }

    private def these(count: Int): String =
      if count == 1 then "the link below" else s"the ${count.toString} links below, in their order,"

    private def legend: Vector[String] =
      if wrongs.findings.isEmpty && wrongs.silent.isEmpty && wrongs.unmarked.isEmpty then
        Vector.empty
      else
        Vector(
          "",
          "The three numbers after a category are of its own articles: how many belong to the " +
            "topic / differ between the wikis / are clearly wrong. Brackets: where the way leaves " +
            "the topic."
        )

    private def finding(one: Wrong): Vector[String] =
      val examples = one.examples.map { example =>
        s"  ${names.article(example.article)}: ${why(example.why)}"
      }
      Vector(
        names.link(one.link),
        s"brings ${Words.counted(one.brings, "clearly wrong article")}; ${loses(one.loses)}",
        s"way: ${names.tallied(one.way, Some(one.marked))}"
      ) ++ lower(one.lower) ++ Vector(s"Wikidata: ${relation(one)}", "such as:") ++ examples ++
        Vector(
          s"to stop it for every topic: ${Findings.offered(one.stop)}",
          s"if it belongs, for the topic's file: ${Findings.offered(one.follow)}"
        )

    private def loses(count: Int): String =
      if count == 0 then "stopping it loses none that belong"
      else s"stopping it loses ${Words.number(count)} that belong"

    /** The nearest of the links below that bring something alone. */
    private def lower(steps: Vector[Lower]): Vector[String] =
      val (bringing, idle) = steps.partition(_.brings > 0)
      if steps.isEmpty then Vector("cut lower: the way ends there")
      else if bringing.isEmpty then
        val below = Words.counted(steps.size, "link")
        Vector(s"cut lower: none of the $below below it on the way brings a wrong article alone")
      else
        val left = bringing.size - LowerShown
        val told = bringing.take(LowerShown).map { step =>
          s"  ${names.link(step.link)}: brings ${Words.number(step.brings)}, " +
            loses(step.loses)
        }
        val rest = Findings.more(left, "link", " on the way, bringing some alone").toVector ++
          Option.when(idle.nonEmpty)(
            s"${Words.counted(idle.size, "link")} below it on the way, bringing nothing alone"
          )
        "or cut lower, in its place:" +: (told ++ rest.map("  " + _))

    private def why(of: WhyWrong): String = of match
      case WhyWrong.Elsewhere(other, reason) =>
        s"in ${names.title(other)} by Wikidata, ${Shown.line(reason.text(item))}"
      case WhyWrong.Nowhere(having) =>
        s"none of ${having.mkString(", ")}, which have it, has it there"

    private def relation(one: Wrong): String =
      val missing = one.relations.notFetched.map(p => s"${word(p)}, ${p.text}, not fetched")
      val lacking = if missing.isEmpty then "" else missing.mkString(" (", "; ", ")")
      val found = one.relations.found.map { relation =>
        if relation.ofChild then s"the subcategory's topic ${says(relation.property)} the parent's"
        else s"the parent's topic ${says(relation.property)} the subcategory's"
      }
      (if found.isEmpty then "none found" else found.mkString("; ")) + lacking

    private def silent: Vector[String] =
      if wrongs.silent.isEmpty then Vector.empty
      else
        val count = wrongs.silent.size
        val places = wrongs.silent.map(_.places).sum
        val head = s"${Words.counted(count, "marked link")} " +
          s"${if count == 1 then "brings" else "bring"} nothing alone, since what lies behind " +
          s"comes by other ways too: the ${Words.counted(places, "place")} behind hold " +
          s"${Words.counted(wrongs.silentHold, "clearly wrong article")} of their own"
        val told = wrongs.silent.take(most).map { one =>
          Vector(
            names.link(one.link),
            s"${Words.counted(one.places, "place")} behind it with " +
              Words.counted(one.holds, "clearly wrong article"),
            s"way: ${names.tallied(one.way, Some(one.marked))}"
          ) ++ lower(one.lower)
        }
        Vector("", head) ++ Findings.numbered(told) ++
          rest(count - most, "marked link")

    private def unmarked: Vector[String] =
      if wrongs.unmarked.isEmpty then Vector.empty
      else
        val count = wrongs.unmarked.size
        val head = s"${Words.counted(count, "place")} without a mark: mostly clearly wrong, but " +
          "the way to it leaves the topic nowhere plainly; together " +
          s"${Words.counted(wrongs.unmarkedHold, "clearly wrong article")} of their own"
        Vector("", head) ++
          Findings.numbered(
            wrongs.unmarked.take(most).map(way => Vector(names.tallied(way, None)))
          ) ++ rest(count - most, "place")

    private def rest(count: Int, what: String): Vector[String] =
      Findings.more(count, what, Findings.ByMost).toVector

  private val words: Map[Property, (String, String)] = Map(
    Property.SubclassOf -> ("kind of", "is a kind of"),
    Property.PartOf -> ("part of", "is a part of"),
    Property.FacetOf -> ("facet of", "is a facet of"),
    Property.StudiedBy -> ("studied by", "is studied by"),
    Property.HasUse -> ("has use", "has as a use")
  )

  private def word(property: Property): String =
    words.get(property).fold(property.text)((name, _) => name)

  private def says(property: Property): String =
    words.get(property).fold(s"has as ${property.text}")((_, says) => says)
