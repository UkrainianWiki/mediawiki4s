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
  def apply(
      names: Names,
      offers: OfferText,
      topic: CategoryNode,
      wrongs: Wrongs,
      most: Int
  ): Vector[String] = Telling(names, offers, topic, wrongs, most).lines

  private final class Telling(
      names: Names,
      offers: OfferText,
      topic: CategoryNode,
      wrongs: Wrongs,
      most: Int
  ):

    private val title = names.title(topic)
    private val item: ItemId => String = names.items(
      wrongs.findings
        .flatMap(_.examples)
        .collect { case WrongArticle(_, WhyWrong.Elsewhere(_, why)) => why }
        .flatMap(_.items)
        .toSet
    )

    def lines: Vector[String] =
      (answer +: (left ++ toDiscuss).toVector) ++ legend ++ Findings.numbered(
        wrongs.findings.zipWithIndex.map((one, at) => finding(one, at > 0))
      ) ++
        Findings
          .more(
            wrongs.further,
            "link",
            s" would take clearly wrong articles away$stopped${Findings.ByMost}"
          )
          .toVector
          .flatMap(Vector("", _)) ++ silent ++ unmarked

    private def answer: String =
      val all = s"$title: ${Words.counted(wrongs.whole, "article")} of its list, the undecided " +
        "ones too, " + (if wrongs.whole == 1 then "is" else "are") + " clearly wrong"
      val gone = wrongs.whole - wrongs.left
      if wrongs.whole == 0 then all
      else if wrongs.findings.isEmpty then s"$all; $looked"
      else
        s"$all; stopping ${these(wrongs.findings.size)} takes ${Words.number(gone)} " +
          s"(${Words.percent(gone, wrongs.whole)}) of them away and leaves ${Words.number(wrongs.left)}"

    /** What was looked at when nothing is found. */
    private def looked: String =
      if wrongs.marked == 0 then
        "only links where a way leaves the topic are looked at, and none is marked as one"
      else if wrongs.further > 0 then
        s"${Words.counted(wrongs.further, "link")} would take some of them away"
      else if wrongs.marked == 1 then
        "only the one marked link, where the ways leave the topic, was looked at, and it brings " +
          "none of them alone"
      else
        s"only the ${Words.counted(wrongs.marked, "marked link")}, where the ways leave the topic, " +
          "were looked at, and none brings any of them alone"

    /** Where the wrong articles are that stay. */
    private def left: Option[String] =
      val of = wrongs.unplaced
      val parts = Vector(
        (wrongs.left - of.articles) -> ("in categories that are mostly clearly wrong, to which " +
          "the links and places below lead"),
        of.mixed -> "in categories of which as many articles belong as are clearly wrong, or more",
        of.few -> ("only in categories of which fewer than " +
          s"${Wrongs.Enough.toString} articles are judged as belonging or clearly wrong")
      ).filter((count, _) => count > 0).map((count, where) => s"${Words.number(count)} $where")
      Option.when(wrongs.left > 0) {
        val unmarked =
          if of.articles == 0 then ""
          else if of.articles == wrongs.left then ". So no link is marked for them"
          else s". So no link is marked for ${Words.number(of.articles)} of them"
        s"Of the ${Words.number(wrongs.left)} left: ${parts.mkString("; ")}$unmarked"
      }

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

    /** What is said of numbers that are counted after the findings. */
    private def stopped: String =
      wrongs.findings.size match
        case 0     => ""
        case 1     => " with finding 1 of the first list stopped"
        case count => s" with findings 1 to ${count.toString} of the first list stopped"

    private def effect(of: Judged): String =
      s"brings ${Words.counted(of.wrong, "clearly wrong article")}; ${loses(of.belong)}; with " +
        s"them go ${Words.number(of.differ)} that differ between the wikis and " +
        s"${Words.number(of.silent)} not judged"

    /** What is said of a finding, before which `others` were found. */
    private def finding(one: Wrong, others: Boolean): Vector[String] =
      val examples = one.examples.map { example =>
        s"  ${names.article(example.article)}: ${why(example.why)}"
      }
      Vector(
        names.link(one.link),
        effect(one.takes)
      ) ++ Option.when(one.alone != one.takes)(
        s"without stopping the links before it: ${effect(one.alone)}"
      ) ++ Vector(s"way: ${names.tallied(one.way, Some(one.marked))}") ++
        lower(one.lower, if others then ", with the links before it stopped" else "") ++ Vector(
          s"Wikidata: ${relation(one)}",
          "such as:"
        ) ++ examples ++
        offers.forTopic(topic, one.stop, one.standing, one.alone, "lose")

    private def loses(count: Int): String =
      if count == 0 then "stopping it loses none that belong"
      else s"stopping it loses ${Words.number(count)} that belong"

    /** The nearest of the links below that bring something alone, when what `counted` says is so.
      */
    private def lower(steps: Vector[Lower], counted: String): Vector[String] =
      val (bringing, idle) = steps.partition(_.brings > 0)
      if steps.isEmpty then Vector("cut lower: the way ends there")
      else if bringing.isEmpty then
        Vector(
          "cut lower: " + (if steps.size == 1 then "the link below it on the way brings no"
                           else
                             s"none of the ${Words.number(steps.size)} links below it on the " +
                               "way brings a") + s" wrong article alone$counted"
        )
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
        s"or cut lower, in its place$counted:" +: (told ++ rest.map("  " + _))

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
          s"${
              if count == 1 then "brings" else "bring"
            } nothing alone$stopped, since what lies behind " +
          "comes by other ways too: the " +
          (if places == 1 then "place behind holds "
           else s"${Words.number(places)} places behind hold ") +
          own(wrongs.silentHold, places)
        val told = wrongs.silent.take(most).map { one =>
          Vector(
            names.link(one.link),
            s"${Words.counted(one.places, "place")} behind it with " +
              Words.counted(one.holds, "clearly wrong article"),
            s"way: ${names.tallied(one.way, Some(one.marked))}"
          ) ++ lower(one.lower, stopped)
        }
        Vector("", head) ++ Findings.numbered(told) ++
          rest(count - most, "marked link")

    private def own(articles: Int, places: Int): String =
      s"${Words.counted(articles, "clearly wrong article")} of " +
        (if places == 1 then "its own" else "their own")

    private def unmarked: Vector[String] =
      if wrongs.unmarked.isEmpty then Vector.empty
      else
        val count = wrongs.unmarked.size
        val head = s"${Words.counted(count, "place")} without a mark: mostly clearly wrong, but " +
          (if count == 1 then "the way to it leaves the topic nowhere plainly; "
           else "the ways to them leave the topic nowhere plainly; together ") +
          own(wrongs.unmarkedHold, count)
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
