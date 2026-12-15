package ua.org.wikimedia.mediawiki4s.bots.oversight

/** How far an account name is itself sensitive. */
enum NameLevel:
  case NotSensitive, Metadata, Everywhere

/** The victim's personal data: strings and the abusing account's name. Nothing here shows a value
  * in its text.
  */
final class Sensitive private (
    val strings: Vector[String],
    val name: String,
    val level: NameLevel
):
  override def toString: String = s"Sensitive(${strings.size} strings, ${level.toString})"

  /** For page text: the strings, plus the name when it is sensitive everywhere. */
  def textMatcher: Matcher =
    Matcher(if level == NameLevel.Everywhere then strings :+ name else strings)

  /** For summaries, log entries, titles and user names: the strings, plus the name unless it is not
    * sensitive.
    */
  def metaMatcher: Matcher =
    Matcher(if level == NameLevel.NotSensitive then strings else strings :+ name)

object Sensitive:
  def apply(strings: Seq[String], name: String, level: NameLevel): Sensitive =
    require(strings.nonEmpty, "no sensitive strings")
    require(strings.forall(s => Matcher.normalised(s).nonEmpty), "a sensitive string is blank")
    require(
      level == NameLevel.NotSensitive || Matcher.normalised(name).nonEmpty,
      "the sensitive name is blank"
    )
    new Sensitive(strings.toVector, name, level)
