package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.file.{InvalidPathException, Path}
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.popular.{Field, Format}

/** What the Write step asks for: the list's format and the three paths. */
final case class WriteAsked(format: Format, list: Path, cards: Path, table: Option[Path])

/** The Write step: where the list, the cards and the review table go, in Codex's classes, and what
  * a write wrote.
  */
object WritePage:

  /** A refusal and the name of the form field it is shown at. */
  type Refusal = (String, String)

  /** The Write step before a count has ended. */
  val waiting: Html =
    html"""<section id="write"><h2>5 Write</h2><p>The list, the cards and the table, once a count has ended.</p></section>"""

  /** The formats offered: each one's field value and label, the command line's names as values. */
  private val Formats: Vector[(Format, String, String)] = Vector(
    (Format.Text, "text", "Text"),
    (Format.Wiki, "wiki", "A wikitext table"),
    (Format.Tsv, "tsv", "TSV")
  )

  /** The form's values for `run`: its format, the list's and the cards' paths named by its period,
    * and no copy of its review table, which is kept as the decisions are made.
    */
  def defaults(run: CountedRun): Vector[(String, String)] =
    val named = period(run.options.from, run.options.to)
    Vector(
      "format" -> valueOf(run.options.format),
      "list" -> listName(run),
      "cards" -> s"cards-$named",
      "table" -> ""
    )

  /** The usual name of the list's file. */
  private[ui] def listName(run: CountedRun): String =
    s"list-${period(run.options.from, run.options.to)}.txt"

  /** How a file names the period: its year when it is a whole year, else `{from}-to-{to}`. */
  def period(from: LocalDate, to: LocalDate): String =
    val wholeYear = from.getDayOfYear == 1 && to == from.withDayOfYear(from.lengthOfYear)
    if wholeYear then from.getYear.toString else s"${from.toString}-to-${to.toString}"

  /** The form field a refusal of `field` is shown at: the list's, the cards' or the table's (the
    * review table read in is the one the table's field writes).
    */
  def fieldName(field: Field): String = field match
    case Field.Out   => "list"
    case Field.Cards => "cards"
    case _           => "table"

  /** What the form asks for, or the refusals by field: an unknown format, a blank path or one that
    * is not a path.
    */
  def read(fields: Vector[(String, String)]): Either[Vector[Refusal], WriteAsked] =
    val format = Formats
      .collectFirst { case (found, value, _) if value == RunForm.value(fields, "format") => found }
      .toRight(Vector("format" -> "Format is text, wiki or tsv"))
    def path(name: String, what: String): Either[Vector[Refusal], Path] =
      val typed = RunForm.value(fields, name)
      if typed.isBlank then Left(Vector(name -> s"give the $what's path"))
      else
        try Right(Path.of(typed))
        catch case _: InvalidPathException => Left(Vector(name -> s"$typed is not a path"))
    val list = path("list", "list file")
    val cards = path("cards", "cards folder")
    val table =
      if RunForm.value(fields, "table").isBlank then Right(None)
      else path("table", "review table").map(Some(_))
    val refusals = Vector(format, list, cards, table).flatMap(_.left.toSeq.flatten)
    val asked =
      for
        chosen <- format
        listPath <- list
        cardsPath <- cards
        tablePath <- table
      yield WriteAsked(chosen, listPath, cardsPath, tablePath)
    asked.left.map(_ => refusals)

  /** The step: the form with the values `fields` hold and each refusal at its field, `messages`
    * above the button and the `lines` of a write below it. The form posts to `write` and is
    * answered with the step, a refusal (a 4xx answer) too; the bot's failure (a 5xx answer) goes to
    * the step's message. With `oob` it replaces the page's section out of band.
    */
  def section(
      fields: Vector[(String, String)],
      refusals: Vector[Refusal],
      messages: Vector[String],
      lines: Vector[String],
      oob: Boolean
  ): Html =
    val byName = refusals.groupMap((name, _) => name)((_, text) => text)
    def at(name: String): Vector[String] = byName.getOrElse(name, Vector.empty)
    def input(name: String, label: String): Html =
      Pages.textField(name, label, "text", RunForm.value(fields, name), at(name))
    val format = Pages.select(
      "format",
      "Format",
      RunForm.value(fields, "format"),
      Formats.map((_, value, label) => value -> label),
      at("format")
    )
    val said = lines.map(line => html"<li>$line</li>")
    html"""<section id="write"${Pages.outOfBand(oob)}><h2>5 Write</h2>
<form id="write-form" class="write-form" method="post" action="write" hx-post="write" hx-target="#write" hx-swap="outerHTML" hx-status:4xx="target:#write swap:outerHTML" hx-status:5xx="target:#write-message swap:innerHTML">
$format
${input("list", RunForm.label(Field.Out))}
${input("cards", RunForm.label(Field.Cards))}
${input("table", RunForm.label(Field.ReviewOut))}
<div id="write-message">${messages.map(Pages.alert)}</div>
<button type="submit" class="cdx-button cdx-button--action-progressive cdx-button--weight-primary">Write</button>
</form>
<ul id="write-lines">$said</ul>
</section>
"""

  private def valueOf(format: Format): String =
    Formats.collectFirst { case (`format`, value, _) => value }.getOrElse(format.toString)
