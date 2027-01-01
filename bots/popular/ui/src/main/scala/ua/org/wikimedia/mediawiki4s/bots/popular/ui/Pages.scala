package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.time.Instant
import java.util.Base64

import ua.org.wikimedia.mediawiki4s.bots.popular.Field
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{Rendered, RenderedSvg}
import ua.org.wikimedia.mediawiki4s.bots.popular.review.{ReviewTable, TableRow, Verdict}

/** The page and its fragments, in Codex's classes. Every address is relative: the page is served at
  * `/{token}/`, so `count` and `assets/…` stay under the token without the markup knowing it. htmx
  * 4 does not pass attributes down, so each element that sends a request carries its own.
  */
object Pages:

  /** The whole page, its tabs ([[steps]]) at `open`: the `account` above the steps where the bot
    * can sign in, the steps, the Run step's `form`, the Progress step's `progress`, the Review and
    * Cards steps' sections ([[review]] and [[cards]], or [[noReview]] and [[noCards]]) and the
    * Write step's ([[WritePage.section]], or [[WritePage.waiting]]), then the Publish step's
    * `publish` where the page can publish.
    */
  def page(
      stage: Stage,
      open: Step,
      account: Html,
      form: Html,
      progress: Html,
      review: Html,
      cards: Html,
      write: Html,
      publish: Html
  ): Html =
    val languages = Languages.all.map(language =>
      html"""<option value="${language.code}">${language.label}</option>"""
    )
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
$account
${steps(stage, open, publish.text.nonEmpty, false)}
<section id="run"><h2>1 Run</h2>$form</section>
<section id="progress"><h2>2 Progress</h2>$progress</section>
$review
$cards
$write
$publish
<datalist id="languages">$languages</datalist>
</body>
</html>
"""

  /** The steps as tabs, `open` the one shown: a radio button each, which the page's CSS shows the
    * section by, so changing the tab asks the bot nothing. The tab of a step with nothing to show
    * at `stage` cannot be chosen ([[Step.ready]]). `publishes` tells whether the page has the
    * Publish step. With `oob` it replaces the page's tabs out of band, which opens `open`.
    */
  def steps(stage: Stage, open: Step, publishes: Boolean, oob: Boolean): Html =
    val ready = Step.ready(stage)
    val tabs =
      shownSteps(publishes).map(step => tab(step, step == open, ready.contains(step), false))
    html"""<div id="steps" class="cdx-tabs"${outOfBand(
        oob
      )}><div class="cdx-tabs__header"><div class="cdx-tabs__list" role="radiogroup" aria-label="Steps">$tabs</div></div></div>"""

  /** The tabs that an ended count opens, each to replace its closed one out of band; the tabs that
    * could be chosen before are not sent, so the chosen one stays.
    */
  def opened(publishes: Boolean): Html =
    val before = Step.ready(Stage.Counting(Ongoing(Instant.EPOCH)))
    Html.join(shownSteps(publishes).filterNot(before.contains).map(tab(_, false, true, true)))

  private def shownSteps(publishes: Boolean): Vector[Step] =
    Step.values.toVector.filter(step => publishes || step != Step.Publish)

  private def tab(step: Step, chosen: Boolean, ready: Boolean, oob: Boolean): Html =
    val on = if chosen then html""" checked="checked"""" else html""
    val closed = if ready then html"" else html""" disabled="disabled""""
    html"""<label id="tab-${step.id}" class="cdx-tabs__list__item"${outOfBand(
        oob
      )}><input id="step-${step.id}" type="radio" name="step" value="${step.id}" autocomplete="off"$on$closed /><span class="cdx-info-chip">${step.number}</span> ${step.title}</label>"""

  /** The Run step's form with the values `fields` hold, each refusal in its field's validation
    * message and `message` above the button. It posts to `count`: a started count's progress
    * replaces the progress fragment, a refused form (a 4xx answer) replaces the form, and the bot's
    * failure (a 5xx answer) goes to the message's place, never over the Progress step. While a
    * count runs (`counting`) its button is off.
    */
  def form(
      fields: Vector[(String, String)],
      refusals: Vector[(Field, String)],
      message: Option[String],
      counting: Boolean
  ): Html = formWith(fields, refusals, message, counting, html"")

  /** The form with the values `fields` hold and nothing refused, marked to replace the page's form
    * out of band (htmx's `hx-swap-oob`, outerHTML of the element with its id): sent beside the
    * progress of a count it started, so no earlier refusal stays on the page.
    */
  def taken(fields: Vector[(String, String)], counting: Boolean): Html =
    formWith(fields, Vector.empty, None, counting, html""" hx-swap-oob="true"""")

  /** The form's button; off while a count runs, which the Progress step can stop. */
  def countButton(counting: Boolean, oob: Boolean): Html =
    val (off, why) =
      if counting then (html""" disabled="disabled"""", " A count is running: see Progress.")
      else (html"", "")
    html"""<p id="count-place"${outOfBand(
        oob
      )}><button id="count-button" type="submit" class="cdx-button cdx-button--action-progressive cdx-button--weight-primary"$off>Count</button>$why</p>"""

  /** The fields under "More settings", which opens when one of them is refused. */
  private val Seldom = Vector("connections", "review")

  private def formWith(
      fields: Vector[(String, String)],
      refusals: Vector[(Field, String)],
      message: Option[String],
      counting: Boolean,
      extra: Html
  ): Html =
    val byName =
      refusals.groupMap((field, _) => RunForm.fieldName(field, fields))((_, text) => text)
    def value(name: String): String = RunForm.value(fields, name)
    def input(name: String, label: String, kind: String): Html =
      textField(name, label, kind, value(name), byName.getOrElse(name, Vector.empty))
    def choice(name: String, label: String, options: Vector[(String, String)]): Html =
      select(name, label, value(name), options, byName.getOrElse(name, Vector.empty))
    val language = field(
      "language",
      "Language",
      html"""<div class="cdx-text-input"><input id="input-language" class="cdx-text-input__input" type="text" name="language" list="languages" autocomplete="off" placeholder="uk, Ukrainian…" value="${value(
          "language"
        )}" /></div>""",
      byName.getOrElse("language", Vector.empty)
    )
    val moreOpen =
      if Seldom.exists(byName.contains) then html""" open="open"""" else html""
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
    val note = html"""<div id="run-message">${message.toVector.map(alert)}</div>"""
    html"""<form id="run-form" class="run-form" method="post" action="count" hx-post="count" hx-target="#progress-fragment" hx-swap="outerHTML" hx-status:4xx="target:#run-form swap:outerHTML" hx-status:5xx="target:#run-message swap:innerHTML"$extra>
$language
${choice("project", "Project", RunForm.Projects)}
${choice("period", "Period", Vector("year" -> "A year", RunForm.Dates -> "From a day to a day"))}
${input("year", "Year", "number")}
${input("from", RunForm.label(Field.From), "date")}
${input("to", RunForm.label(Field.To), "date")}
$articles
${input("top", RunForm.label(Field.Top), "number")}
${input("spare", RunForm.label(Field.Spare), "number")}
${input("min-views", RunForm.label(Field.MinViews), "number")}
<details id="more-settings" class="cdx-accordion"$moreOpen><summary><h3 class="cdx-accordion__header"><span class="cdx-accordion__header__title">More settings</span></h3></summary><div class="cdx-accordion__content">
$allTraffic
${input("connections", RunForm.label(Field.Connections), "number")}
${input("review", RunForm.label(Field.ReviewIn), "text")}
</div></details>
$note
${countButton(counting, false)}
</form>
"""

  /** Where the run is at `now` and its lines. While a count runs it asks for itself again every
    * second, and a poll the bot fails to answer (a 5xx answer) leaves it as it is, to ask again;
    * otherwise it stays as it is. The button that stops a count stands beside what each poll
    * replaces, so that no click is lost to a poll; the page's CSS shows it while there is one.
    */
  def progress(stage: Stage, lines: Vector[String], now: Instant): Html =
    html"""<div id="progress-fragment">${progressStatus(stage, lines, now)}
<button id="stop-count" type="button" class="cdx-button cdx-button--action-destructive" hx-post="count/stop" hx-swap="none">Stop</button>
<pre id="progress-lines">${told(lines)}</pre></div>
"""

  /** `lines` as the progress shows them, each ended, so that more can follow. */
  private def told(lines: Vector[String]): String = lines.map(_ + "\n").mkString

  /** `lines` to stand after those the page shows, which stay as they are. */
  def newLines(lines: Vector[String]): Html =
    if lines.isEmpty then html""
    else html"""<pre hx-swap-oob="beforeend:#progress-lines">${told(lines)}</pre>"""

  /** All of a run's `lines`, in the place of those the page shows. */
  def allLines(lines: Vector[String]): Html =
    html"""<pre id="progress-lines" hx-swap-oob="true">${told(lines)}</pre>"""

  /** Where the run is at `now`, above its `lines`. While it counts it polls every second with the
    * lines the page shows ([[ProgressMark]]).
    */
  def progressStatus(stage: Stage, lines: Vector[String], now: Instant): Html =
    val polling = stage match
      case Stage.Counting(_) =>
        html""" hx-get="progress/${ProgressMark.of(
            lines
          )}" hx-trigger="every 1s" hx-swap="outerHTML" hx-status:5xx="swap:none""""
      case _ => html""
    val status = stage match
      case Stage.Idle            => html"<p>No count yet.</p>"
      case Stage.Counting(count) => ProgressBar(count, now)
      case Stage.Stopped         =>
        message(
          "notice",
          "status",
          "Stopped. The months and days fetched whole are kept, so counting them again is quicker."
        )
      case Stage.Failed(why)  => alert(why)
      case Stage.Counted(run) =>
        val options = run.options
        val counted = run.report.ranking.rows.size
        val told = message(
          "success",
          "status",
          s"Counted ${counted.toString} articles of ${options.wiki}, " +
            s"${options.from.toString} to ${options.to.toString}."
        )
        html"""$told<p><label class="cdx-button" for="step-review">Review the articles</label></p>"""
    html"""<div id="progress-status"$polling>$status</div>"""

  /** The Review step before a count has ended. */
  val noReview: Html =
    html"""<section id="review"><h2>3 Review</h2><p>The table of the counted articles, once a count has ended.</p></section>"""

  /** The Cards step before a count has ended. */
  val noCards: Html =
    html"""<section id="cards"><h2>4 Cards</h2><p>The cards' previews, once a count has ended.</p></section>"""

  /** The Cards step of an ended count: the form of its settings ([[cardForm]]) and a place for the
    * drawings, which asks for them (`GET cards`) as soon as it is on the page, so the page and the
    * progress do not wait for the cards' fonts and logos. The bot's failure to answer (a 5xx
    * answer) is told in that place, which stays for the drawings a decision brings. With `oob` the
    * step replaces the page's section out of band.
    */
  def cards(settings: Html, oob: Boolean): Html =
    html"""<section id="cards"${outOfBand(
        oob
      )}><h2>4 Cards</h2>$settings<div id="card-drawings" hx-get="cards" hx-trigger="load" hx-swap="outerHTML" hx-status:5xx="target:#drawing-message swap:innerHTML"><p id="drawing-message">Drawing the cards.</p></div></section>"""

  /** The Review step of an ended count: where the decisions are kept (`file`), the summary
    * ([[summary]]), the place for a refused decision's message, and a row per counted article of
    * `table` ([[row]]; the rows kept from an earlier table are not shown), below the form of the
    * mobile limits ([[flagForm]]). With `oob` it replaces the page's section out of band.
    */
  def review(
      table: Vector[TableRow],
      file: Path,
      summary: Html,
      limits: Html,
      oob: Boolean
  ): Html =
    html"""<section id="review"${outOfBand(oob)}><h2>3 Review</h2>
<p id="review-kept">Your decisions are saved as you make them, in ${file.toAbsolutePath.toString}, and used again when you count this wiki the next time.</p>
$summary
$limits
<p>Ticked articles are left out of the list, and the next ones take their places. Those whose mobile share is outside the limits, perhaps not read by people, are ticked for you: untick one to keep it.</p>
${reviewMessage(false)}
${reviewTable(table)}
</section>
"""

  /** The rows of `table` that have a place, which a change of the mobile limits replaces. */
  def reviewTable(table: Vector[TableRow]): Html =
    val rows = table.filter(_.place.isDefined).map(row)
    html"""<div id="review-table" class="cdx-table"><div class="cdx-table__table-wrapper"><table class="cdx-table__table">
<thead><tr><th scope="col">Place</th><th scope="col">Title, and its name on a card</th><th scope="col">Readers</th><th scope="col">Mobile</th><th scope="col">Leave out, and why</th></tr></thead>
<tbody>
$rows
</tbody>
</table></div></div>"""

  /** One counted article's row: its place, title, readers, mobile share and flag, and the
    * decisions, a card name (under the title, to compare them) and a tick to leave it out with a
    * reason beside it (shown while it is ticked), as inputs that post all three on a change. The
    * answer swaps nothing into the row, where the person may be typing in another input: the
    * summary and the cards come out of band, and a refusal (a 4xx answer) or the bot's failure (a
    * 5xx answer) goes to the review's message.
    */
  def row(row: TableRow): Html =
    val id = row.pageId.fold("")(_.value.toString)
    val posted =
      html"""hx-post="review/$id" hx-trigger="change" hx-swap="none" hx-include="closest tr" hx-status:4xx="target:#review-message swap:innerHTML" hx-status:5xx="target:#review-message swap:innerHTML""""
    val ticked = if row.leaveOut.reason.isDefined then html""" checked="checked"""" else html""
    val why = row.leaveOut match
      case Verdict.Out(typed) => typed
      case _                  => None
    val hint = if row.leaveOut == Verdict.Flagged then ReviewTable.Flag else "e.g. main page"
    def input(name: String, label: String, value: Option[String], hint: Option[String]): Html =
      val placeholder = hint.fold(html"")(text => html""" placeholder="$text"""")
      val typed = value.getOrElse("")
      html"""<div class="cdx-text-input"><input id="input-$name-$id" class="cdx-text-input__input" type="text" name="$name" value="$typed" aria-label="$label: ${row.title.value}"$placeholder $posted /></div>"""
    val flag =
      if row.flagged then
        html"""<span class="cdx-icon cdx-icon--medium" title="${ReviewTable.Flag}"><svg xmlns="http://www.w3.org/2000/svg" width="20" height="20" viewBox="${Icons.ViewBox}" role="img" aria-label="${ReviewTable.Flag}"><title>${ReviewTable.Flag}</title><path fill="currentColor" d="${Icons.Alert}" /></svg></span>"""
      else html""
    val place = row.place.fold("")(_.toString)
    val readers = row.readers.fold("")(_.toString)
    val mobile = row.mobile.fold("")(share => s"${share.toString}%")
    val cardName = input("card_name", "Card name", row.cardName, row.suggestedName)
    val reason = input("reason", "Reason to leave out (optional)", why, Some(hint))
    html"""<tr id="row-$id"><td>$place</td><td class="article">${row.title.value}$cardName</td><td>$readers</td><td><div class="beside">$mobile$flag</div></td><td><div class="beside"><div class="cdx-checkbox"><div class="cdx-checkbox__wrapper"><input id="input-leave_out-$id" class="cdx-checkbox__input" type="checkbox" name="leave_out" value="on" aria-label="Leave out: ${row.title.value}"$ticked $posted /><span class="cdx-checkbox__icon"></span></div></div>$reason</div></td></tr>"""

  /** What the review makes of the list: the lines of `Review.notes`, how short the list is,
    * `conflicts` (rows of the table for one article twice) and why the table on disk lacks a
    * decision. With `oob` it replaces the page's summary out of band.
    */
  def summary(
      notes: Vector[String],
      shortBy: Int,
      conflicts: Vector[String],
      unsaved: Option[String],
      oob: Boolean
  ): Html =
    val lines = notes.map(line => html"<p>$line</p>")
    val short =
      if shortBy > 0 then
        Vector(
          message(
            "warning",
            "status",
            s"list short by ${shortBy.toString}: raise Extra articles and count again"
          )
        )
      else Vector.empty
    val twice = conflicts.map(alert)
    val failed = unsaved.toVector.map(alert)
    html"""<div id="summary"${outOfBand(oob)}>$lines$short$twice$failed</div>"""

  /** The four cards as images of their SVGs (each SVG carries element ids, which four inline copies
    * would repeat in one page) and the names a card had to cut, or why there are none. They stand
    * below their settings, and with `oob` replace the page's out of band, never the settings, where
    * the person may be typing.
    */
  def drawings(previews: Either[String, Rendered], oob: Boolean): Html =
    val shown = previews match
      case Left(why)       => message("notice", "status", why)
      case Right(rendered) =>
        val images = rendered.svgs.map(preview)
        val cut = rendered.cut.map(name =>
          html"<p>name cut on a card: $name; give a shorter one in card_name</p>"
        )
        html"""<div class="card-previews">$images</div>$cut"""
    html"""<div id="card-drawings"${outOfBand(oob)}>$shown</div>"""

  /** A card's image, which a click opens in full over the page, and a link that saves its file: by
    * its own address, since the desktop app's window opens no `data:` address.
    */
  private def preview(svg: RenderedSvg): Html =
    val data = Base64.getEncoder.encodeToString(svg.svg.getBytes(UTF_8))
    val source = s"data:image/svg+xml;base64,$data"
    val name = s"${svg.look.name.capitalize} ${svg.shape.fileName}"
    val full = s"full-${svg.look.name}-${svg.shape.fileName}"
    html"""<figure><button type="button" class="card-preview" popovertarget="$full" aria-label="$name card in full"><img src="$source" alt="$name card" /></button><figcaption>$name <a class="cdx-button cdx-button--fake-button cdx-button--fake-button--enabled" href="download/cards/${svg.fileName}" download="${svg.fileName}">Download SVG</a></figcaption><div id="$full" class="card-full" popover="auto"><button type="button" class="cdx-button" popovertarget="$full" popovertargetaction="hide">Close</button><img src="$source" alt="$name card" /></div></figure>"""

  /** The cards' settings, posted at each change: the answer is the cards drawn with them, or why
    * they were refused.
    */
  def cardForm(fields: Vector[(String, String)]): Html =
    val figma = settingFields(Vector(Field.BarWidth), fields)
    val asked = RunForm.value(fields, RunForm.fieldName(Field.BarWidth, fields)).nonEmpty
    val open = if asked then html""" open="open"""" else html""
    val inputs = settingFields(Vector(Field.CardRows), fields)
    val folded =
      html"""<details id="figma-settings" class="cdx-accordion"$open><summary><h3 class="cdx-accordion__header"><span class="cdx-accordion__header__title">For Figma</span></h3></summary><div class="cdx-accordion__content"><p>Changes only the file cards.csv, not the cards below.</p>$figma</div></details>"""
    settings("card-drawings", "cards", html"$inputs$folded")

  /** The limits of the mobile share that flag an article, posted at each change: the answer is the
    * review's table with the flags they give, or why they were refused.
    */
  def flagForm(fields: Vector[(String, String)]): Html =
    val inputs = settingFields(Vector(Field.FlagBelow, Field.FlagAbove), fields)
    settings("review-table", "flags", html"$inputs")

  private def settingFields(about: Vector[Field], fields: Vector[(String, String)]): Vector[Html] =
    about.map { field =>
      val name = RunForm.fieldName(field, fields)
      textField(name, RunForm.label(field), "number", RunForm.value(fields, name), Vector.empty)
    }

  /** The place below the settings posted to `action` for why they were refused, empty. With `oob`
    * it replaces the page's out of band.
    */
  def settingsMessage(action: String, oob: Boolean): Html =
    html"""<div id="$action-message"${outOfBand(oob)}></div>"""

  /** A form of `inputs` that posts them to `action` as they are typed. The answer replaces the
    * element `target`, never the form, so that nothing typed meanwhile is lost; a later change ends
    * the request of an earlier one.
    */
  private def settings(target: String, action: String, inputs: Html): Html =
    val message = s"$action-message"
    html"""<form class="settings" method="post" action="$action" hx-post="$action" hx-trigger="input delay:700ms, change" hx-sync="this:replace" hx-target="#$target" hx-swap="outerHTML" hx-status:4xx="target:#$message swap:innerHTML" hx-status:5xx="target:#$message swap:innerHTML">$inputs${settingsMessage(
        action,
        false
      )}</form>"""

  /** A refused decision's message, for the Review step's message place. */
  def refusal(text: String): Html = alert(text)

  /** The Review step's place for a refused decision's message, empty. With `oob` it replaces the
    * page's place out of band, clearing a refusal a later decision has made good.
    */
  def reviewMessage(oob: Boolean): Html = html"""<div id="review-message"${outOfBand(oob)}></div>"""

  private[ui] def outOfBand(oob: Boolean): Html =
    if oob then html""" hx-swap-oob="true"""" else html""

  private[ui] def alert(text: String): Html = message("error", "alert", text)

  private[ui] def message(kind: String, role: String, text: String): Html =
    html"""<div class="cdx-message cdx-message--block cdx-message--$kind" role="$role"><span class="cdx-message__icon"></span><div class="cdx-message__content">$text</div></div>"""

  /** A field's label, with a button that opens its explanation where [[FieldHelp]] has one. */
  private def label(name: String, text: String): Html =
    val help = FieldHelp.of(name).map { why =>
      html"""<button id="help-button-$name" type="button" class="cdx-button cdx-button--weight-quiet cdx-button--icon-only cdx-button--size-small" popovertarget="help-$name" aria-label="Help: $text"><span class="cdx-icon cdx-icon--small"><svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="${Icons.ViewBox}" aria-hidden="true"><path fill="currentColor" d="${Icons.Help}" /></svg></span></button><div id="help-$name" class="cdx-popover" popover="auto">$why</div>"""
    }
    val description = FieldHelp
      .line(name)
      .map(line => html"""<span class="cdx-label__description">$line</span>""")
    html"""<div class="cdx-label"><label class="cdx-label__label" for="input-$name"><span class="cdx-label__label__text">$text</span></label>${help.toVector}${description.toVector}</div>"""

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

  private[ui] def textField(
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

  private[ui] def select(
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

  private[ui] def checkbox(name: String, text: String, checked: Boolean): Html =
    val on = if checked then html""" checked="checked"""" else html""
    html"""<div id="field-$name" class="cdx-field"><div class="cdx-checkbox"><div class="cdx-checkbox__wrapper"><input id="input-$name" class="cdx-checkbox__input" type="checkbox" name="$name" value="on"$on /><span class="cdx-checkbox__icon"></span><div class="cdx-checkbox__label cdx-label"><label class="cdx-label__label" for="input-$name"><span class="cdx-label__label__text">$text</span></label></div></div></div></div>"""
