package ua.org.wikimedia.mediawiki4s.replicas

/** What became of the items of one comparison: of `asked` values (one for a question that names a
  * whole list) how many items were compared, how many were left out because the wiki changed
  * meanwhile (`excused`), and what differs.
  */
final case class Comparison(
    asked: Int,
    compared: Int,
    excused: Int,
    differences: Vector[Difference]
):

  /** Why the comparison does not show that the two sides agree; `least` items have to be compared.
    */
  def wrong(least: Int): Option[String] =
    val reasons = few(least) ++ tooManyExcused ++
      Option.when(differences.nonEmpty)(Differences.told(differences))
    Option.when(reasons.nonEmpty)(reasons.mkString("; "))

  private def few(least: Int): Option[String] =
    if compared >= least then None
    else if compared > 0 then Some(s"too few to compare: $compared, at least $least are needed")
    else if excused > 0 then
      Some(s"nothing to compare: all $excused items were left out, ${Comparison.Later}")
    else Some(s"nothing to compare: ${Comparison.Nothing}")

  private def tooManyExcused: Option[String] =
    val all = asked.max(compared + excused)
    val most = Comparison.part(all, Comparison.Excusable).max(1)
    Option.when(compared > 0 && excused > most)(
      s"too many left out: $excused of $all, at most $most may be, ${Comparison.Later}"
    )

object Comparison:

  /** The percentage of the items that may be left out, or one item of a short list. In an hour few
    * of some hundred quiet pages change. When more do, the replica is far behind or a template that
    * the pages share was edited, and what is left shows too little.
    */
  val Excusable: Int = 10

  /** The percentage of the asked values that have to be compared: what may be left out, and as many
    * again that neither side has, as a page deleted or an account hidden since it was chosen.
    */
  val Needed: Int = 80

  private val Whole = 100
  private val Nothing = "the question gave nothing, what it names may have another name now"
  private val Later = "run it again later"

  /** How many of `asked` values have to come, one at least. */
  def mostOf(asked: Int): Int =
    // Rounded up.
    (asked - part(asked, Whole - Needed)).max(1)

  /** Why `count` items are not enough where `least` are needed. */
  def lacking(count: Int, least: Int): Option[String] =
    if count >= least then None
    else if count == 0 then Some(Nothing)
    else Some(s"only $count came, at least $least are needed")

  private def part(all: Int, percent: Int): Int = all * percent / Whole
