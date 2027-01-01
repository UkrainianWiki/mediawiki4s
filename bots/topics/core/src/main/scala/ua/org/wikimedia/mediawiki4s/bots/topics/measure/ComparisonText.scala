package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** How a verdict writes what differs. A share is written as it is after, in percent, and its change
  * in points; a number of the judges as a part of 1, with its change and the 90% interval of that.
  */
private[measure] final class ComparisonText(compared: Comparison):

  import ComparisonText.{number, signed}
  import compared.{after, before, general, local}

  /** What a follow entry breaks. */
  def broken: Vector[String] =
    val loops = compared.newLoops.map { loop =>
      val more = loop.size - ComparisonText.MostNamed
      val rest = if more > 0 then s" and ${more.toString} more" else ""
      s"a new loop: ${loop.take(ComparisonText.MostNamed).mkString(", ")}$rest"
    }
    val pairs = compared.newPairs.map { (pair, was) =>
      val old = was.fold("")(share => s", ${Shares.percent(share)} before")
      val ceiling = Shares.percent(pair.ceiling)
      s"${names(pair)} share ${Shares.percent(pair.share)}$old, and may share $ceiling"
    }
    loops ++ compared.newInside.map(inside) ++ pairs

  /** The numbers a follow entry rests on, and what else it changes. */
  def certain: Vector[String] =
    val overlap = Option.when(compared.overlapPossible != 0)(overlapText)
    val wrong = voted("clearly wrong of the certain", _.wrongCertain)
    written(reachText("certain", _.reachCertain), wrong.toVector, overlap ++ leaks)

  /** The numbers a stop entry rests on, and what else it changes. */
  def possible: Vector[String] =
    val reach =
      if compared.reachCertain.exists(_ != 0) then reachText("certain", _.reachCertain)
      else Vector.empty
    val wrong = voted("clearly wrong of the possible", _.wrongPossible).toVector :+ {
      val now = general.map(_.wrongAfter).sum
      val change = signedCount(now - general.map(_.wrongBefore).sum)
      s"${String.format(Locale.ROOT, "%,d", now)} such articles in the general topics' lists ($change)"
    }
    written(overlapText +: reachText("possible", _.reachPossible), wrong, reach ++ leaks)

  /** What a line that declares something changes: the subjects inside another and the pairs above
    * their ceiling that are found no more, and those that now are.
    */
  def declared: String =
    val told =
      compared.settledInside.map(pair => s"${inside(pair)}, which is no finding any more") ++
        compared.newInside.map(pair => s"${inside(pair)}, which is now a finding") ++
        ceilings("certain", _.overlapCertain) ++ ceilings("possible", _.overlapPossible)
    if told.isEmpty then "no finding of the subjects changes" else told.mkString("; ")

  private def ceilings(what: String, overlap: Scores => OverlapResult): Vector[String] =
    def listed(pairs: Vector[PairOverlap], others: Vector[PairOverlap], how: String) =
      val known = others.map(Comparison.ends).toSet
      val moved = pairs.filterNot(pair => known(Comparison.ends(pair)))
      Option.when(moved.nonEmpty) {
        val named = moved.map(pair => s"${names(pair)} (${Shares.percent(pair.share)})")
        s"$what overlap: ${named.mkString(", ")} $how"
      }
    val was = overlap(before).above
    val is = overlap(after).above
    listed(was, is, "no longer above the ceiling").toVector ++
      listed(is, was, "now above the ceiling")

  private def written(
      own: Vector[String],
      wrong: Vector[String],
      side: IterableOnce[String]
  ): Vector[String] =
    val vote =
      if general.isEmpty then Vector("no general topic is judged")
      else
        val numbers = right.toVector ++
          Vector(voted("found", _.found), voted("score", _.score), voted("kept", _.kept)).flatten
        val judging = s"judged by ${general.size.toString} general ${topicWord(general.size)}"
        s"$judging: ${(numbers ++ wrong).mkString(", ")}" +: worst("general", general).toVector
    val changed =
      s"${compared.changed.toString} of ${after.perTopic.size.toString} topics changed"
    val apart = alone("Wikidata", compared.byWikidata) ++ alone("the wikis", compared.byWikis)
    (own ++ vote ++ apart ++ locals :+ changed).concat(side)

  /** What one of the judges says alone of the general topics. */
  private def alone(judge: String, topics: Vector[Compared]): Option[String] =
    val numbers = Vector[(String, Voted => Double)](
      "found" -> (_.found),
      "score" -> (_.score),
      "kept" -> (_.kept),
      "clearly wrong of the certain" -> (_.wrongCertain)
    ).flatMap((name, of) => told(name, of, topics, ""))
    val count = s"${topics.size.toString} general ${topicWord(topics.size)}"
    Option.when(topics.nonEmpty)(
      s"by $judge alone, $count: ${(toldRight(topics) ++ numbers).mkString(", ")}"
    )

  /** The mean of a number and its mean change, without an interval. */
  private def told(
      name: String,
      of: Voted => Double,
      topics: Vector[Compared],
      rest: String
  ): Option[String] =
    for
      is <- Voted.mean(topics.map(_.after))
      change <- Change.of(topics.map(_.change(of)))
    yield s"$name ${number(of(is))} (${signed(change.mean)}$rest)"

  /** The same of right, over those of `topics` where it says something on both sides. */
  private def toldRight(topics: Vector[Compared]): Option[String] =
    told("right", _.right, topics.filter(_.judgedBoth), unjudged(topics))

  /** How many of `topics` have no judged certain article on one side, with what leads to it. */
  private def unjudged(topics: Vector[Compared]): String =
    val without = topics.count(!_.judgedBoth)
    if without == 0 then ""
    else s"; ${without.toString} ${topicWord(without)} without judged articles left out"

  /** What the judges say of the local topics, by which no entry is judged. */
  private def locals: Vector[String] =
    val numbers = toldRight(local) ++ told("score", _.score, local, "")
    if local.isEmpty then Vector.empty
    else s"local topics, not judging: ${numbers.mkString(", ")}" +: worst("local", local).toVector

  private def worst(kind: String, topics: Vector[Compared]): Option[String] =
    topics.minByOption(_.fall).map { topic =>
      if topic.fall < 0 then s"the $kind topic that falls most, ${fall(topic)}"
      else s"no $kind topic falls"
    }

  /** A topic with the changes of its right and score. */
  def fall(topic: Compared): String =
    topic.right match
      case Some(right) =>
        s"${topic.title}: right changes by ${signed(right)}, score by ${signed(topic.score)}"
      case None => s"${topic.title}: score changes by ${signed(topic.score)}"

  /** A topic with one number of the judges, before and after. */
  def moved(topic: Compared, name: String, of: Voted => Double): String =
    s"${topic.title}: $name ${number(of(topic.before))} to ${number(of(topic.after))}"

  private def right: Option[String] =
    val both = general.filter(_.judgedBoth)
    numbered("right", both, _.right, compared.right, unjudged(general))

  private def voted(name: String, of: Voted => Double): Option[String] =
    numbered(name, general, of, compared.change(of), "")

  private def numbered(
      name: String,
      topics: Vector[Compared],
      of: Voted => Double,
      change: Option[Change],
      rest: String
  ): Option[String] =
    Voted.mean(topics.map(_.after)).zip(change).map { (is, by) =>
      val interval = by.interval
        .fold("")(ends => s", ${signed(ends.low)} to ${signed(ends.high)}")
      s"$name ${number(of(is))} (${signed(by.mean)}$interval$rest)"
    }

  private def reachText(what: String, of: Scores => Reach): Vector[String] =
    points(s"$what reach from the root", of(_).root) +:
      Option
        .when(of(before).subjects.isDefined && of(after).subjects.isDefined) {
          points("from the main subjects", scores => of(scores).subjects.getOrElse(0.0))
        }
        .toVector

  private def overlapText: String =
    points("possible overlap, of all articles", _.overlapPossible.ofAll)

  private def leaks: Option[String] =
    val change = after.leaks - before.leaks
    Option.when(change != 0)(s"leaks ${after.leaks.toString} (${signedCount(change)})")

  private def points(name: String, of: Scores => Double): String =
    val change = ComparisonText.signed("%+.2f", Shares.points(of(after) - of(before)))
    s"$name ${Shares.percent(of(after))} ($change)"

  private def signedCount(change: Int): String =
    if change > 0 then s"+${change.toString}" else change.toString

  private def topicWord(count: Int): String = if count == 1 then "topic" else "topics"

  private def inside(pair: Inside): String = s"${pair.inner} lies inside ${pair.outer}"

  private val titles: Map[CategoryNode, String] =
    after.perTopic.map(topic => topic.topic -> topic.title).toMap

  private def names(pair: PairOverlap): String = s"${titles(pair.a)} and ${titles(pair.b)}"

private[measure] object ComparisonText:

  /** How many categories of a loop are named. */
  private val MostNamed = 10

  /** A number of the judges. */
  def number(value: Double): String = String.format(Locale.ROOT, "%.3f", value)

  /** A change of one. */
  def signed(change: Double): String = signed("%+.4f", change)

  /** `change` by `format`, which writes a sign; a change that is written as nothing has none. */
  private def signed(format: String, change: Double): String =
    val text = String.format(Locale.ROOT, format, change)
    if text.exists(digit => digit >= '1' && digit <= '9') then text else text.drop(1)
