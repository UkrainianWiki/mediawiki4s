package ua.org.wikimedia.mediawiki4s.bots.popular.ui

/** Which lines of a run a page shows, in the address it polls: how many and their hash. By it the
  * poll answers only the lines the page lacks, so that a text selected among those it has stays
  * selected.
  */
object ProgressMark:
  private val Form = "([0-9]{1,9})-(-?[0-9]{1,10})".r

  /** The mark of a page that shows `lines`. */
  def of(lines: Vector[String]): String = s"${lines.size.toString}-${lines.hashCode.toString}"

  /** Those of `lines` that the page of `mark` lacks; `None` when what it shows is not their
    * beginning (another count's lines, or more of them than are kept), so all must be sent.
    */
  def added(mark: String, lines: Vector[String]): Option[Vector[String]] =
    mark match
      case Form(count, hash) =>
        val (shown, more) = lines.splitAt(count.toInt)
        Option.when(shown.size.toString == count && shown.hashCode.toString == hash)(more)
      case _ => None
