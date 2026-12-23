package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import ua.org.wikimedia.mediawiki4s.bots.popular.Field

/** The page and its fragments, in Codex's classes. Every address is relative: the page is served at
  * `/{token}/`, so `count` and `assets/…` stay under the token without the markup knowing it. htmx
  * 4 does not pass attributes down, so each element that sends a request carries its own.
  */
object Pages:

  /** The whole page: the five steps, the Run step's `form` and the Progress step's `progress`. */
  def page(form: Html, progress: Html): Html =
    html"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<title>Popular articles</title>
<link rel="stylesheet" href="assets/codex.style.css" />
<link rel="stylesheet" href="assets/page.css" />
<script src="assets/htmx.min.js"></script>
</head>
<body>
<h1>Popular articles</h1>
<section id="run"><h2>1 Run</h2>$form</section>
<section id="progress"><h2>2 Progress</h2>$progress</section>
<section id="review"><h2>3 Review</h2><p>The table of the counted articles, once a count has ended.</p></section>
<section id="cards"><h2>4 Cards</h2><p>The cards' previews, once a count has ended.</p></section>
<section id="write"><h2>5 Write</h2><p>The list, the cards and the table, once a count has ended.</p></section>
</body>
</html>
"""

  /** The Run step's form with the values `fields` hold, each refusal in its field's validation
    * message and `message` above the button. It posts to `count`: a started count's progress
    * replaces the progress fragment, a refused form (a 4xx answer) replaces the form.
    */
  def form(
      fields: Vector[(String, String)],
      refusals: Vector[(Field, String)],
      message: Option[String]
  ): Html = formWith(fields, refusals, message, html"")

  /** The form with the values `fields` hold and nothing refused, marked to replace the page's form
    * out of band (htmx's `hx-swap-oob`, outerHTML of the element with its id): sent beside the
    * progress of a count it started, so no earlier refusal stays on the page.
    */
  def taken(fields: Vector[(String, String)]): Html =
    formWith(fields, Vector.empty, None, html""" hx-swap-oob="true"""")

  private def formWith(
      fields: Vector[(String, String)],
      refusals: Vector[(Field, String)],
      message: Option[String],
      extra: Html
  ): Html =
    val byName =
      refusals.groupMap((field, _) => RunForm.fieldName(field, fields))((_, text) => text)
    def value(name: String): String = RunForm.value(fields, name)
    def input(name: String, label: String, kind: String): Html =
      textField(name, label, kind, value(name), byName.getOrElse(name, Vector.empty))
    def choice(name: String, label: String, options: Vector[(String, String)]): Html =
      select(name, label, value(name), options, byName.getOrElse(name, Vector.empty))
    val articles = choice(
      "selection",
      "Articles",
      Vector("top" -> "The most read", RunForm.MinViews -> "Every article above a number of views")
    )
    val allTraffic =
      checkbox(
        "all-traffic",
        "Also count views by crawlers and scripts",
        value("all-traffic").nonEmpty
      )
    val note = message.fold(html"")(text => html"""<div id="run-message">${alert(text)}</div>""")
    html"""<form id="run-form" class="run-form" method="post" action="count" hx-post="count" hx-target="#progress-fragment" hx-swap="outerHTML" hx-status:4xx="target:#run-form swap:outerHTML"$extra>
${input("wiki", RunForm.label(Field.Wiki), "text")}
${choice("period", "Period", Vector("year" -> "A year", RunForm.Dates -> "From a day to a day"))}
${input("year", "Year", "number")}
${input("from", RunForm.label(Field.From), "date")}
${input("to", RunForm.label(Field.To), "date")}
$articles
${input("top", RunForm.label(Field.Top), "number")}
${input("spare", RunForm.label(Field.Spare), "number")}
${input("min-views", RunForm.label(Field.MinViews), "number")}
$allTraffic
${input("card-rows", RunForm.label(Field.CardRows), "number")}
${input("bar-width", RunForm.label(Field.BarWidth), "number")}
${input("flag-below", RunForm.label(Field.FlagBelow), "number")}
${input("flag-above", RunForm.label(Field.FlagAbove), "number")}
${input("connections", RunForm.label(Field.Connections), "number")}
${input("review", RunForm.label(Field.ReviewIn), "text")}
$note
<button type="submit" class="cdx-button cdx-button--action-progressive cdx-button--weight-primary">Count</button>
</form>
"""

  /** Where the run is and its lines. While a count runs it asks for itself again every second;
    * otherwise it stays as it is.
    */
  def progress(stage: Stage, lines: Vector[String]): Html =
    val polling = stage match
      case Stage.Counting(_, _) =>
        html""" hx-get="progress" hx-trigger="every 1s" hx-swap="outerHTML""""
      case _ => html""
    val status = stage match
      case Stage.Idle                  => html"<p>No count yet.</p>"
      case Stage.Counting(done, total) =>
        val counted =
          if total == 0 then html"<p>Counting: reading the dumps' files.</p>"
          else html"<p>Counting: $done of $total files.</p>"
        html"""$counted<div class="cdx-progress-bar cdx-progress-bar--inline" role="progressbar" aria-label="Counting"><div class="cdx-progress-bar__bar"></div></div>"""
      case Stage.Failed(why)  => alert(why)
      case Stage.Counted(run) =>
        val options = run.options
        val counted = run.report.ranking.rows.size
        message(
          "success",
          "status",
          s"Counted ${counted.toString} articles of ${options.wiki}, " +
            s"${options.from.toString} to ${options.to.toString}."
        )
    html"""<div id="progress-fragment"$polling>
$status
<pre id="progress-lines">${lines.mkString("\n")}</pre>
</div>
"""

  private def alert(text: String): Html = message("error", "alert", text)

  private def message(kind: String, role: String, text: String): Html =
    html"""<div class="cdx-message cdx-message--block cdx-message--$kind" role="$role"><span class="cdx-message__icon"></span><div class="cdx-message__content">$text</div></div>"""

  private def label(name: String, text: String): Html =
    html"""<div class="cdx-label"><label class="cdx-label__label" for="input-$name"><span class="cdx-label__label__text">$text</span></label></div>"""

  /** A field: its label, its control, and its refusals as the validation message. */
  private def field(name: String, text: String, control: Html, refusals: Vector[String]): Html =
    val status = if refusals.isEmpty then "" else " cdx-field--status-error"
    val validation =
      if refusals.isEmpty then html""
      else
        html"""<div class="cdx-field__validation-message">${refusals.map(refusal =>
            html"""<div class="cdx-message cdx-message--inline cdx-message--error"><span class="cdx-message__icon"></span><div class="cdx-message__content">$refusal</div></div>"""
          )}</div>"""
    html"""<div id="field-$name" class="cdx-field$status">${label(
        name,
        text
      )}<div class="cdx-field__control">$control</div>$validation</div>"""

  private def textField(
      name: String,
      text: String,
      kind: String,
      value: String,
      refusals: Vector[String]
  ): Html =
    val status = if refusals.isEmpty then "" else " cdx-text-input--status-error"
    field(
      name,
      text,
      html"""<div class="cdx-text-input$status"><input id="input-$name" class="cdx-text-input__input" type="$kind" name="$name" value="$value" /></div>""",
      refusals
    )

  private def select(
      name: String,
      text: String,
      chosen: String,
      options: Vector[(String, String)],
      refusals: Vector[String]
  ): Html =
    val items = options.map { (option, shown) =>
      val selected = if option == chosen then html""" selected="selected"""" else html""
      html"""<option value="$option"$selected>$shown</option>"""
    }
    field(
      name,
      text,
      html"""<select id="input-$name" class="cdx-select" name="$name">$items</select>""",
      refusals
    )

  private def checkbox(name: String, text: String, checked: Boolean): Html =
    val on = if checked then html""" checked="checked"""" else html""
    html"""<div id="field-$name" class="cdx-field"><div class="cdx-checkbox"><div class="cdx-checkbox__wrapper"><input id="input-$name" class="cdx-checkbox__input" type="checkbox" name="$name" value="on"$on /><span class="cdx-checkbox__icon"></span><div class="cdx-checkbox__label cdx-label"><label class="cdx-label__label" for="input-$name"><span class="cdx-label__label__text">$text</span></label></div></div></div></div>"""
