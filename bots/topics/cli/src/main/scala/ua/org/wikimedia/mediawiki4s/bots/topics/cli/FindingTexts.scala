package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.Shown
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.*
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** What `leaks` prints. */
private[cli] object LeaksText:

  /** The lines about `leaks`, found of so many different `declared` foreign pairs. */
  def apply(names: Names, declared: Int, leaks: Leaks): Vector[String] =
    if declared == 0 then
      Vector(
        "the rulebook declares nothing foreign: foreign.tsv has no line, or is not there. So no " +
          "leak can be looked for, which does not mean that there are none"
      )
    else
      val gone = declared - leaks.looked
      val pairs = s"${Words.counted(leaks.looked, "foreign pair")} of foreign.tsv that " +
        (if leaks.looked == 1 then "was" else "were") + " looked for"
      val lacking = Option.when(gone > 0) {
        val name = if gone == 1 then "names" else "name"
        s"${Words.counted(gone, "further pair")} $name a category that the run does not have, and " +
          s"${if gone == 1 then "was" else "were"} not looked for"
      }
      if leaks.looked == 0 then lacking.toVector
      else if leaks.ways == 0 then s"none of the $pairs is reached" +: lacking.toVector
      else
        val head = s"${Words.number(leaks.ways)} of the $pairs can still be reached; the places " +
          "that most of the ways lead through:"
        (head +: lacking.toVector) ++ Findings.numbered(leaks.findings.map(leak(names, _))) ++
          Findings.more(leaks.leftOut, "place", Findings.ByMost) ++ direct(names, leaks)

  private def leak(names: Names, leak: Leak): Vector[String] =
    val lock = leak.lock match
      case Left(why)   => Vector(s"no lock is offered: ${why.reason}")
      case Right(lock) =>
        ends(leak.ways, lock.ends) +: OfferText.line(
          lock.mark,
          Vector(
            "if its members have nothing in common, a lock for every topic, in marks.tsv (what " +
              "the topics lose by it was not counted):"
          )
        )
    Vector(
      names.title(leak.category),
      s"on ${Words.counted(leak.ways, "way")} of ${Words.counted(leak.subjects, "subject")}",
      s"the longest: ${names.way(leak.example)}"
    ) ++ lock

  /** What a lock alone does to the `ways` through its category, of which it ends so many. */
  private def ends(ways: Int, ended: Int): String =
    val left = ways - ended
    if left == 0 then s"a lock on it alone ends all ${Words.number(ways)} of these leaks"
    else
      s"a lock on it alone ends ${Words.number(ended)} of these ${Words.number(ways)} leaks; " +
        s"for the other ${Words.number(left)} the foreign category can still be reached"

  private def direct(names: Names, leaks: Leaks): Vector[String] =
    if leaks.direct.isEmpty then Vector.empty
    else
      Vector("", "a subject holds a category foreign to it at once by:") ++
        Findings.indented(leaks.direct.map(names.link))

/** What `gaps` prints. */
private[cli] object GapsText:

  /** How many topics of a gap are named. */
  private val Topics = 3

  /** The lines about `gaps`; `isJudged` tells whether a topic has a judge. */
  def apply(
      names: Names,
      offers: OfferText,
      gaps: Gaps,
      isJudged: CategoryNode => Boolean
  ): Vector[String] =
    if gaps.findings.isEmpty then Vector("no undecided link would settle an article")
    else
      Vector(
        s"${Words.counted(gaps.findings.size + gaps.leftOut, "group")} of undecided links would " +
          "settle articles; those that would settle the most, all their links followed:",
        "A large gap is no advice to follow it: look at how many of its articles belong and how " +
          "many are clearly wrong."
      ) ++ Findings.numbered(gaps.findings.map(gap(names, offers, _, isJudged))) ++
        Findings.more(gaps.leftOut, "group", Findings.ByMost)

  private def gap(
      names: Names,
      offers: OfferText,
      gap: Gap,
      isJudged: CategoryNode => Boolean
  ): Vector[String] =
    val (judged, others) = gap.topics.partition(of => isJudged(of.topic))
    val without = others.map(_.judged.articles).sum
    val told = byTopic(names, gap.topics, isJudged)
    val links = gap.links.flatMap { link =>
      val line = link.follow match
        case Left(why)   => Vector(s"    ${offers.none(why)}")
        case Right(mark) =>
          // A link with a topic that no judge speaks of has no line.
          val where = s"to follow it for every topic, in ${OfferText.Marks}:"
          Findings.indented(OfferText.line(mark, OfferText.thin(link.settled).toVector :+ where))
      val says = said(link.judged, link.toDiscuss, link.unjudged)
      s"  ${Words.number(link.articles)}  ${names.link(link.link)}: $says" +: (opened(
        names,
        link.opens,
        isJudged
      ) ++ line)
    }
    Vector(
      s"${common(names, gap.common)}: ${Words.counted(gap.links.size + gap.linksLeftOut, "link")}, " +
        Words.counted(gap.articles, "article"),
      said(
        judged.map(_.judged).foldLeft(Judged.none)(_ + _),
        judged.map(_.toDiscuss).sum,
        without
      ),
      "by topic:"
    ) ++ told ++
      ("what a link settles alone:" +: links) ++
      Findings.more(gap.linksLeftOut, "link", "").map("  " + _)

  /** What the line of a link would open beside what it settles. */
  private def opened(
      names: Names,
      opens: Vector[PerTopic],
      isJudged: CategoryNode => Boolean
  ): Vector[String] =
    if opens.isEmpty then Vector.empty
    else
      ("its line would also open it where a lock or a rule stops it now:" +:
        byTopic(names, opens, isJudged)).map("    " + _)

  /** The topics with the most articles, and how many further ones there are. */
  private def byTopic(
      names: Names,
      topics: Vector[PerTopic],
      isJudged: CategoryNode => Boolean
  ): Vector[String] =
    val told = topics.take(Topics).map { of =>
      val says =
        if isJudged(of.topic) then Findings.judged(of.judged) + toDiscuss(of.toDiscuss)
        else "no judge"
      s"  ${names.title(of.topic)}: ${Words.number(of.judged.articles)}: $says"
    }
    told ++ Findings.more(topics.size - Topics, "topic", "").map("  " + _)

  /** What is said of articles of several topics, `without` of them in topics without a judge. */
  private def said(judged: Judged, discussed: Int, without: Int): String =
    Findings.judged(judged) + toDiscuss(discussed) +
      (if without == 0 then "" else s", ${Words.number(without)} in topics without a judge")

  private def toDiscuss(count: Int): String =
    if count == 0 then "" else s" (${Words.number(count)} of them behind links to discuss)"

  private def common(names: Names, common: Common): String = common match
    case Common.Word(word)                  => s"both names have the word «${Shown.line(word)}»"
    case Common.Fact(property, value, main) =>
      val whose = if main then "the main topics of both" else "both"
      s"$whose state ${property.text} ${names.items(Set(value))(value)}"
    case Common.Nothing => "a link by itself"

/** What `overlaps` prints. */
private[cli] object OverlapsText:

  /** The two parts of the lists that are compared: what it is called, what one of it is called,
    * what its losses are called, and what becomes of them.
    */
  private enum Part(val name: String, val one: String, val lost: String, val stays: String):
    case Certain
        extends Part(
          "certain",
          "a certain article",
          " certain articles",
          "; what leaves the certain articles may stay as undecided"
        )
    case Whole extends Part("certain and undecided", "an article", "", "")

  def apply(names: Names, offers: OfferText, overlaps: Overlaps): Vector[String] =
    val count = overlaps.findings.size + overlaps.leftOut
    val local = Option.when(overlaps.local.nonEmpty) {
      "local subjects of subjects.tsv are compared with none: " +
        overlaps.local.map(names.title).mkString(", ")
    }
    if count == 0 then
      val which = if local.isEmpty then "" else "general "
      s"no two ${which}subjects share more than they may" +: local.toVector
    else
      val head = s"${Words.counted(count, "pair")} of subjects " +
        (if count == 1 then "shares" else "share") + " more articles than they may:"
      Vector(
        head,
        "No judge is asked here whether what a stop takes away belongs. A line in marks.tsv " +
          "holds for every topic; what others than the two lose by it was not counted."
      ) ++ local ++ Findings.numbered(overlaps.findings.map(finding(names, offers, _))) ++
        Findings.more(overlaps.leftOut, "pair", Findings.ByMost)

  private def finding(names: Names, offers: OfferText, one: Finding): Vector[String] =
    s"${names.title(one.a)} and ${names.title(one.b)}" +:
      (one.certain.toVector.flatMap(shared(names, offers, Part.Certain, _)) ++
        one.possible.toVector.flatMap(shared(names, offers, Part.Whole, _)))

  private def shared(
      names: Names,
      offers: OfferText,
      part: Part,
      of: Shared
  ): Vector[String] =
    val links = of.links.flatMap { link =>
      val alone = Option.when(link.alone != Loss(link.shared, link.from)) {
        s"    without stopping the links before it: ${Words.number(link.alone.shared)} shared; " +
          losing(names, part, link.alone.from)
      }
      Vector(
        s"  ${names.link(link.link)}: ${Words.number(link.shared)} shared",
        s"    when it is stopped, ${losing(names, part, link.from)}"
      ) ++ alone ++ Vector(s"    way: ${names.way(link.way)}") ++ stop(offers, link)
    }
    val rest = Vector(
      "by one further link each, not shown" -> of.further,
      "only by stopping several more links, beside those named" -> of.together,
      "whatever is stopped, since both subjects hold them themselves" -> of.staying
    ).filter((_, count) => count > 0).map((how, count) => s"  ${Words.number(count)}: $how")
    val overlap = of.overlap
    Vector(
      s"${part.name} articles: ${Words.number(overlap.shared)} shared, " +
        s"${Words.share(overlap.share)} of the smaller list; they may share " +
        Words.share(overlap.ceiling)
    ) ++ (if of.links.isEmpty then Vector.empty
          else
            s"the links that bring them, each counted with those before it stopped${part.stays}:" +: links) ++
      (if rest.isEmpty then rest else "the others go:" +: rest) ++
      OfferText.line(
        of.declare,
        Vector(
          "if they may share so much, in marks.tsv, in the place of any other share of the two:"
        )
      )

  private def losing(names: Names, part: Part, from: Vector[Losing]): String =
    if from.isEmpty then s"neither loses ${part.one}"
    else
      from
        .map { of =>
          s"${names.title(of.topic)} loses ${Words.number(of.articles)}${part.lost}, of them " +
            s"${Words.number(of.shared)} shared and ${Words.number(of.others)} not"
        }
        .mkString("; ")

  private def stop(offers: OfferText, link: SharedLink): Vector[String] = link.stop match
    case Left(why)   => (offers.none(why) +: link.standing.map(offers.held)).map("    " + _)
    case Right(mark) =>
      val before = link.standing.map(line => s"${offers.held(line)}; it has to go for this one:")
      Findings.indented(OfferText.line(mark, before.toVector))

/** What `cuts` prints. */
private[cli] object CutsText:

  def apply(names: Names, offers: OfferText, cuts: Cuts): Vector[String] =
    val unjudged = Option.when(cuts.unjudged.nonEmpty) {
      s"without a judge, so nothing is said of them: ${cuts.unjudged.map(names.title).mkString(", ")}"
    }
    val several = Option.when(cuts.together > 0) {
      s"${belonging(cuts.together)} only when the links of two or more entries are open"
    }
    val told =
      if cuts.findings.isEmpty then
        val of = if cuts.unjudged.isEmpty then "" else " a topic that has a judge"
        Vector(s"no entry alone cuts an article that belongs off$of")
      else
        val count = Words.counted(cuts.findings.size + cuts.leftOut, "time")
        val head =
          s"$count an entry cuts articles off a topic they belong to; most of what a stop " +
            "keeps out it may keep out rightly:"
        head +: (Findings.numbered(cuts.findings.map(cut(names, offers, _))) ++
          Findings.more(cuts.leftOut, "cut", Findings.ByMost))
    told ++ (several ++ unjudged).toVector.flatMap(Vector("", _))

  private def cut(names: Names, offers: OfferText, cut: Cut): Vector[String] =
    val links = cut.links.flatMap { link =>
      val alone = Option.when(link.alone != link.judged) {
        s"    without the links before it: ${Findings.judged(link.alone)}"
      }
      val line = offers.forTopic(cut.topic, link.follow, link.standing, link.alone, "gain")
      Vector(
        s"  ${names.link(link.link)}: ${Findings.judged(link.judged)}"
      ) ++ alone ++ Vector(s"    way: ${names.way(link.way)}") ++ Findings.indented(line)
    }
    Vector(
      s"${Shown.line(cut.entry)}, in ${names.title(cut.topic)}",
      s"keeps out: ${Findings.judged(cut.judged)}"
    ) ++ (if links.isEmpty then links else "one link after another, opening it brings:" +: links) ++
      Option.when(cut.further > 0) {
        s"${belonging(cut.further)} by further links, not shown"
      } ++ joint(names, cut.joint)

  /** `1 article that belongs comes`, `2 articles that belong come`. */
  private def belonging(count: Int): String =
    val s = if count == 1 then "s" else ""
    s"${Words.counted(count, "article")} that belong$s come$s"

  private def joint(names: Names, joint: Joint): Vector[String] =
    if joint.articles == 0 then Vector.empty
    else
      val outer = joint.outer.flatMap { link =>
        Vector(
          s"  ${names.link(link.link)}: behind it ${Findings.judged(link.behind)}",
          s"    way: ${names.way(link.way)}"
        )
      }
      val head = s"${belonging(joint.articles)} only when several links of it are " +
        "open at once; the ways to them leave the topic at:"
      head +: (outer ++ Findings.more(joint.leftOut, "such link", "").map("  " + _))
