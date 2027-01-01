package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import ua.org.wikimedia.mediawiki4s.bots.popular.publish.CardFiles
import ua.org.wikimedia.mediawiki4s.bots.popular.{CardPublish, Field}

/** The Publish step: the list to a page of the wiki, the cards to Wikimedia Commons, each shown
  * before it is written.
  */
object PublishPage:

  /** One of the step's two forms: its id, where it posts, and its fields' settings by name. */
  enum Part(val id: String, val action: String):
    case List extends Part("publish-list-form", "publish/list")
    case Cards extends Part("publish-cards-form", "publish/cards")

  /** The categories stand in one field: no title holds this character. */
  private val Separator = '|'

  private val Names: Vector[(Field, String)] = Vector(
    Field.PublishList -> "page",
    Field.CardPrefix -> "prefix",
    Field.CardLicence -> "licence",
    Field.CardCategory -> "categories"
  )

  /** The step while it cannot publish, `why` saying what is missing. */
  def waiting(why: String, oob: Boolean): Html =
    html"""<section id="publish"${Pages.outOfBand(oob)}><h2>6 Publish</h2><p>$why</p></section>"""

  val NoRun: String = "The list and the cards on the wikis, once a count has ended."
  val NoAccount: String = "Sign in above to publish the list and the cards."
  val NoSignIn: String =
    "Publishing takes an account: start the bot with one's credentials, as its guide says."

  /** The step for `run`, with where the publication is. */
  def section(run: CountedRun, publication: Publication, oob: Boolean): Html =
    val list = form(Part.List, Vector.empty, Vector.empty, Vector.empty, false)
    val cards = form(Part.Cards, defaults(run), Vector.empty, Vector.empty, false)
    html"""<section id="publish"${Pages.outOfBand(oob)}><h2>6 Publish</h2>
<p>Nothing is written before you have seen it and said so.</p>
$list
$cards
${progress(publication, None)}
</section>
"""

  private def defaults(run: CountedRun): Vector[(String, String)] =
    Vector(
      "prefix" -> CardFiles.defaultPrefix(run.options.wiki),
      "licence" -> CardPublish.DefaultLicence
    )

  /** What the form `part` asks for; its settings are checked where they are used. */
  def read(part: Part, fields: Vector[(String, String)]): PublishAsked =
    def typed(name: String): String = RunForm.value(fields, name).trim
    part match
      case Part.List  => PublishAsked.List(typed("page"))
      case Part.Cards =>
        PublishAsked.Cards(
          CardPublish(
            Some(typed("prefix")).filter(_.nonEmpty),
            typed("licence"),
            typed("categories").split(Separator).toVector.map(_.trim).filter(_.nonEmpty),
            typed("replace").nonEmpty
          )
        )

  /** A form with the values `fields` hold, each refusal at its field and `messages` above the
    * button. Its answer is the publication's place, or the form again when it is refused.
    */
  def form(
      part: Part,
      fields: Vector[(String, String)],
      refusals: Vector[(Field, String)],
      messages: Vector[String],
      oob: Boolean
  ): Html =
    def at(field: Field): Vector[String] =
      refusals.collect { case (`field`, text) => text }.distinct
    def input(field: Field): Html =
      val name = Names.collectFirst { case (`field`, found) => found }.getOrElse("")
      Pages.textField(name, RunForm.label(field), "text", RunForm.value(fields, name), at(field))
    val named = Names.map((field, _) => field)
    val elsewhere = refusals.collect { case (field, text) if !named.contains(field) => text }
    val inputs = part match
      case Part.List  => input(Field.PublishList)
      case Part.Cards =>
        val replace = Pages.checkbox(
          "replace",
          "Replace the cards that are on Commons",
          RunForm.value(fields, "replace").nonEmpty
        )
        html"${input(Field.CardPrefix)}${input(Field.CardLicence)}${input(Field.CardCategory)}$replace"
    val title = part match
      case Part.List  => "The list, on the counted wiki"
      case Part.Cards => "The cards, on Wikimedia Commons"
    val button = part match
      case Part.List  => "Preview the list's page"
      case Part.Cards => "Preview the cards' files"
    val said = (messages ++ elsewhere).distinct.map(Pages.alert)
    html"""<form id="${part.id}" class="publish-form"${Pages.outOfBand(
        oob
      )} method="post" action="${part.action}" hx-post="${part.action}" hx-target="#publication" hx-swap="outerHTML" hx-status:4xx="target:#${part.id} swap:outerHTML" hx-status:5xx="target:#${part.id}-message swap:innerHTML">
<h3>$title</h3>
$inputs
<div id="${part.id}-message">$said</div>
<button type="submit" class="cdx-button">$button</button>
</form>"""

  /** Where the publication is, with `message` above it. While one is under way it asks for itself
    * again every second. Only a preview that ended well has a button to publish.
    */
  def progress(publication: Publication, message: Option[String]): Html =
    val polling = publication match
      case Publication.Working(_, _) =>
        html""" hx-get="publication" hx-trigger="every 1s" hx-swap="outerHTML" hx-status:5xx="swap:none""""
      case _ => html""
    val shown = publication match
      case Publication.Idle                  => html""
      case Publication.Working(false, lines) =>
        html"<p>Reading what is there.</p>${told(lines)}"
      case Publication.Working(true, lines) => html"<p>Publishing.</p>${told(lines)}"
      case Publication.Previewed(id, lines) =>
        html"""<p>This is what would be written. Nothing has been yet.</p>${told(lines)}
<form method="post" action="publish/confirm/$id" hx-post="publish/confirm/$id" hx-target="#publication" hx-swap="outerHTML" hx-status:4xx="target:#publication swap:outerHTML" hx-status:5xx="target:#publication-message swap:innerHTML"><button type="submit" class="cdx-button cdx-button--action-progressive cdx-button--weight-primary">Publish</button></form>"""
      case Publication.Done(lines, ok) =>
        val end =
          if ok then Pages.message("success", "status", "Published.")
          else Pages.alert("Not published, or not all of it.")
        html"$end${told(lines)}"
    html"""<div id="publication"$polling><div id="publication-message">${message.toVector
        .map(Pages.alert)}</div>$shown</div>
"""

  private def told(lines: Vector[String]): Html = html"<pre>${lines.mkString("\n")}</pre>"
