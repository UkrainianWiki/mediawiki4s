package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.Shown
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.*
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** What `leaks` prints. */
private[cli] object LeaksText:

  /** The lines about `leaks`, found of so many `declared` foreign pairs. */
  def apply(names: Names, declared: Int, leaks: Leaks): Vector[String] =
    if declared == 0 then
      Vector(
        "the rulebook declares nothing foreign: foreign.tsv has no line, or is not there. So no " +
          "leak can be looked for, which does not mean that there are none"
      )
    else
      val pairs = Words.counted(declared, "foreign pair")
      val head = s"${Words.number(leaks.ways)} of the $pairs that foreign.tsv declares can still " +
        "be reached; the places that most of the ways lead through:"
      if leaks.ways == 0 then Vector(s"none of the $pairs that foreign.tsv declares is reached")
      else
        head +: (Findings.numbered(leaks.findings.map(leak(names, _))) ++
          Findings.more(leaks.leftOut, "place", Findings.ByMost).toVector ++ direct(names, leaks))

  private def leak(names: Names, leak: Leak): Vector[String] =
    val lock = leak.lock match
      case Left(why)   => s"no lock is offered: ${why.reason}"
      case Right(lock) =>
        s"if its members have nothing in common, a lock: ${Findings.offered(lock)}"
    Vector(
      names.title(leak.category),
      s"on ${Words.counted(leak.ways, "way")} of ${Words.counted(leak.subjects, "subject")}",
      s"the longest: ${names.way(leak.example)}",
      lock
    )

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
  def apply(names: Names, gaps: Gaps, isJudged: CategoryNode => Boolean): Vector[String] =
    if gaps.findings.isEmpty then Vector("no undecided link would settle an article")
    else
      Vector(
        s"${Words.counted(gaps.findings.size + gaps.leftOut, "group")} of undecided links would " +
          "settle articles; those that would settle the most, all their links followed:",
        "A large gap is no advice to follow it: look at how many of its articles belong and how " +
          "many are clearly wrong."
      ) ++ Findings.numbered(gaps.findings.map(gap(names, _, isJudged))) ++
        Findings.more(gaps.leftOut, "group", Findings.ByMost)

  private def gap(names: Names, gap: Gap, isJudged: CategoryNode => Boolean): Vector[String] =
    val (judged, others) = gap.topics.partition(of => isJudged(of.topic))
    val without = others.map(_.judged.articles).sum
    val told = gap.topics.take(Topics).map { of =>
      val says =
        if isJudged(of.topic) then Findings.judged(of.judged) + toDiscuss(of.toDiscuss)
        else "no judge"
      s"  ${names.title(of.topic)}: ${Words.number(of.judged.articles)}: $says"
    }
    val links = gap.links.map { link =>
      s"  ${Words.number(link.articles)}  ${names.link(link.link)}: ${Findings.offered(link.follow)}"
    }
    Vector(
      s"${common(names, gap.common)}: ${Words.counted(gap.links.size + gap.linksLeftOut, "link")}, " +
        Words.counted(gap.articles, "article"),
      Findings.judged(judged.map(_.judged).foldLeft(Judged.none)(_ + _)) +
        toDiscuss(judged.map(_.toDiscuss).sum) +
        (if without == 0 then "" else s", ${Words.number(without)} in topics without a judge"),
      "by topic:"
    ) ++ told ++ Findings.more(gap.topics.size - Topics, "topic", "").map("  " + _) ++
      ("what a link settles alone, and the line to follow it:" +: links) ++
      Findings.more(gap.linksLeftOut, "link", "").map("  " + _)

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

  def apply(names: Names, overlaps: Overlaps): Vector[String] =
    if overlaps.findings.isEmpty then Vector("no two subjects share more than they may")
    else
      val count = overlaps.findings.size + overlaps.leftOut
      s"${Words.counted(count, "pair")} of subjects share more articles than they may:" +:
        (Findings.numbered(overlaps.findings.map(finding(names, _))) ++
          Findings.more(overlaps.leftOut, "pair", Findings.ByMost))

  private def finding(names: Names, one: Finding): Vector[String] =
    s"${names.title(one.a)} and ${names.title(one.b)}" +:
      (one.certain.toVector.flatMap(shared(names, "certain", _)) ++
        one.possible.toVector.flatMap(shared(names, "certain and undecided", _)))

  private def shared(names: Names, what: String, of: Shared): Vector[String] =
    val links = of.links.flatMap { link =>
      val losing =
        link.from.map(part => s"${names.title(part.topic)} ${Words.number(part.articles)}")
      Vector(
        s"  ${names.link(link.link)}: ${Words.number(link.shared)} shared",
        s"    stopping it takes articles from: ${losing.mkString(", ")}; " +
          s"${Words.number(link.others)} of them not shared",
        s"    way: ${names.way(link.way)}",
        s"    ${Findings.offered(link.stop)}"
      )
    }
    val rest = Vector(
      "by one further link each, not shown" -> of.further,
      "only by stopping several more links, beside those named" -> of.together,
      "whatever is stopped, since both subjects hold them themselves" -> of.staying
    ).filter((_, count) => count > 0).map((how, count) => s"  ${Words.number(count)}: $how")
    val overlap = of.overlap
    Vector(
      s"$what articles: ${Words.number(overlap.shared)} shared, " +
        s"${Words.share(overlap.share)} of the smaller list; they may share " +
        Words.share(overlap.ceiling)
    ) ++ (if of.links.isEmpty then Vector.empty else "the links that bring them:" +: links) ++
      (if rest.isEmpty then rest else "the others go:" +: rest) :+
      s"if they may share so much: ${Findings.offered(of.declare)}"

/** What `cuts` prints. */
private[cli] object CutsText:

  def apply(names: Names, cuts: Cuts): Vector[String] =
    val unjudged = Option.when(cuts.unjudged.nonEmpty) {
      s"without a judge, so nothing is said of them: ${cuts.unjudged.map(names.title).mkString(", ")}"
    }
    val several = Option.when(cuts.together > 0) {
      s"${Words.counted(cuts.together, "article")} that belong come only when the links of two or " +
        "more entries are open"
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
        head +: (Findings.numbered(cuts.findings.map(cut(names, _))) ++
          Findings.more(cuts.leftOut, "cut", Findings.ByMost))
    told ++ (several ++ unjudged).toVector.flatMap(Vector("", _))

  private def cut(names: Names, cut: Cut): Vector[String] =
    val links = cut.links.flatMap { link =>
      Vector(
        s"  ${names.link(link.link)}: ${Findings.judged(link.judged)}",
        s"    way: ${names.way(link.way)}",
        s"    ${Findings.offered(link.follow)}"
      )
    }
    Vector(
      s"${Shown.line(cut.entry)}, in ${names.title(cut.topic)}",
      s"keeps out: ${Findings.judged(cut.judged)}"
    ) ++ (if links.isEmpty then links else "one link after another, opening it brings:" +: links) ++
      Option.when(cut.further > 0) {
        s"${Words.counted(cut.further, "article")} that belong by further links, not shown"
      } ++ joint(names, cut.joint)

  private def joint(names: Names, joint: Joint): Vector[String] =
    if joint.articles == 0 then Vector.empty
    else
      val outer = joint.outer.flatMap { link =>
        Vector(
          s"  ${names.link(link.link)}: behind it ${Findings.judged(link.behind)}",
          s"    way: ${names.way(link.way)}"
        )
      }
      val head = s"${Words.counted(joint.articles, "article")} that belong only when several " +
        "links of it are open at once; the ways to them leave the topic at:"
      head +: (outer ++ Findings.more(joint.leftOut, "such link", "").map("  " + _))
