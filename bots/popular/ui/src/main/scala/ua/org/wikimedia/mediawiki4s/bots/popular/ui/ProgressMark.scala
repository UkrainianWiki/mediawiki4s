package ua.org.wikimedia.mediawiki4s.bots.popular.ui

/** What a page shows of a run's progress, in the address it polls: how many lines and their hash,
  * and the files counted. By it the poll answers nothing while nothing has changed, and else only
  * the lines the page lacks, so that a text selected among those it has stays selected.
  */
object ProgressMark:
  private val Form = "([0-9]{1,9})-(-?[0-9]{1,10})-.*".r

  /** The mark of a page that shows `stage` and `lines`. */
  def of(stage: Stage, lines: Vector[String]): String =
    val files = stage match
      case Stage.Counting(done, total) => s"${done.toString}-${total.toString}"
      case _                           => "0-0"
    s"${lines.size.toString}-${lines.hashCode.toString}-$files"

  /** Those of `lines` that the page of `mark` lacks; `None` when what it shows is not their
    * beginning (another count's lines, or more of them than are kept), so all must be sent.
    */
  def added(mark: String, lines: Vector[String]): Option[Vector[String]] =
    mark match
      case Form(count, hash) =>
        val (shown, more) = lines.splitAt(count.toInt)
        Option.when(shown.size.toString == count && shown.hashCode.toString == hash)(more)
      case _ => None
