package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.popular.Format

/** What the Write step asks for: the list's format, the folder for the files and whether a copy of
  * the review table goes there too.
  */
final case class WriteAsked(format: Format, folder: Path, copy: Boolean)

/** The Write step, in Codex's classes: the folder the files go to, chosen among this computer's,
  * the files with a download of each, and what a write wrote.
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

  /** The format whose field value is `value`. */
  def format(value: String): Option[Format] =
    Formats.collectFirst { case (found, `value`, _) => found }

  /** The form's values for `run`: its format, `folder`, and no copy of its review table, which is
    * kept as the decisions are made.
    */
  def defaults(run: CountedRun, folder: Path): Vector[(String, String)] =
    Vector("format" -> valueOf(run.options.format), "folder" -> folder.toString)

  /** What the form asks for, or the refusals by field: an unknown format, a blank folder or one
    * that is not a path.
    */
  def read(fields: Vector[(String, String)]): Either[Vector[Refusal], WriteAsked] =
    val chosen = asked(fields)
    val folder = Folders
      .path(RunForm.value(fields, "folder"))
      .toRight("folder" -> "choose a folder for the files")
    val refusals = Vector(chosen, folder).flatMap(_.left.toOption)
    val read =
      for
        format <- chosen
        place <- folder
      yield WriteAsked(format, place, RunForm.value(fields, "copy").nonEmpty)
    read.left.map(_ => refusals)

  /** The form's format. */
  def asked(fields: Vector[(String, String)]): Either[Refusal, Format] =
    format(RunForm.value(fields, "format")).toRight("format" -> "Format is text, wiki or tsv")

  /** The step of `run`: the form with the values `fields` hold and each refusal at its field,
    * `messages` above the button, and below it the `lines` of a write and the files. The form posts
    * to `write` and is answered with the step, a refusal (a 4xx answer) too; the bot's failure (a
    * 5xx answer) goes to the step's message. Without a run there are no files. With `oob` it
    * replaces the page's section out of band.
    */
  def section(
      run: Option[CountedRun],
      fields: Vector[(String, String)],
      refusals: Vector[Refusal],
      messages: Vector[String],
      lines: Vector[String],
      oob: Boolean
  ): Html =
    val byName = refusals.groupMap((name, _) => name)((_, text) => text)
    def at(name: String): Vector[String] = byName.getOrElse(name, Vector.empty)
    val formats = Pages.select(
      "format",
      "Format of the list",
      RunForm.value(fields, "format"),
      Formats.map((_, value, label) => value -> label),
      at("format")
    )
    val copy = Pages.checkbox(
      "copy",
      "Put a copy of the review table there too",
      RunForm.value(fields, "copy").nonEmpty
    )
    val said = lines.map(line => html"<li>$line</li>")
    val shown = run.map(found => files(found, asked(fields).getOrElse(found.options.format)))
    html"""<section id="write"${Pages.outOfBand(oob)}><h2>5 Write</h2>
<form id="write-form" class="write-form" method="post" action="write" hx-post="write" hx-target="#write" hx-swap="outerHTML" hx-status:4xx="target:#write swap:outerHTML" hx-status:5xx="target:#write-message swap:innerHTML">
<div hx-post="write/files" hx-trigger="change" hx-target="#write-files" hx-swap="outerHTML" hx-status:4xx="target:#write-message swap:innerHTML" hx-status:5xx="target:#write-message swap:innerHTML">$formats</div>
${folderPlace(RunForm.value(fields, "folder"), at("folder"))}
$copy
${held(run.flatMap(found => Workspace.held(found, found.reviewed)).getOrElse(Vector.empty), false)}
<div id="write-message">${messages.map(Pages.alert)}</div>
<button type="submit" class="cdx-button cdx-button--action-progressive cdx-button--weight-primary">Write</button>
</form>
<ul id="write-lines">$said</ul>
${shown.toVector}
</section>
"""

  /** Why the review holds the list back, empty when it does not. With `oob` it replaces the page's
    * out of band.
    */
  def held(why: Vector[String], oob: Boolean): Html =
    val shown = why.map(Pages.message("warning", "status", _))
    html"""<div id="write-held"${Pages.outOfBand(oob)}>$shown</div>"""

  /** The files of `run` with its list in `format`, each with its download: the list, the review
    * table and, when they can be drawn, the cards.
    */
  def files(run: CountedRun, format: Format): Html =
    val named = WriteFiles.of(run.options, format)
    val drawn = run.options.cards.nonEmpty && run.names.nonEmpty
    val cards = if drawn then Downloads.CardFiles else Vector.empty
    val rows =
      Vector(
        file(named.list, "the list", s"download/list/${valueOf(format)}"),
        file(named.table, "the review table", "download/table")
      ) ++ cards.map { name =>
        val what = if name.endsWith(".svg") then "a card" else "the cards' numbers, for Figma"
        file(s"${named.cards}/$name", what, s"download/cards/$name")
      }
    html"""<div id="write-files"><h3>Files</h3><p>Write puts them in the folder; Download saves one through the browser.</p><ul class="files">$rows</ul></div>"""

  private def file(name: String, what: String, address: String): Html =
    html"""<li><span><code>$name</code> $what</span> <a class="cdx-button cdx-button--fake-button cdx-button--fake-button--enabled" href="$address" download="" aria-label="Download $name">Download</a></li>"""

  /** The field of the folder with the button that opens this computer's folders, which are asked
    * for then and shown over the page.
    */
  def folderPlace(value: String, refusals: Vector[String]): Html =
    val field = Pages.textField("folder", "Folder for the files", "text", value, refusals)
    html"""<div id="folder-place">$field<button type="button" id="folder-browse" class="cdx-button" popovertarget="folder-browser" hx-post="write/folders" hx-target="#folder-shown" hx-swap="outerHTML" hx-status:5xx="target:#write-message swap:innerHTML">Browse…</button><div id="folder-browser" popover="auto"><div id="folder-shown"></div></div></div>"""

  /** A folder of this computer: the folders to go to from it, and the choice of it. */
  def folders(listing: Listing): Html =
    val up = listing.parent.map(goTo(_, "↑ Up"))
    val inside = listing.inside.map(path => goTo(path, Folders.name(path)))
    val why = listing.why.map(Pages.message("warning", "status", _))
    val none = Option.when(inside.isEmpty && why.isEmpty)(html"<p>No folders inside.</p>")
    html"""<div id="folder-shown"><p id="folder-at"><strong>${listing.at.toString}</strong></p>
<ul id="folder-list">${up.toVector ++ inside}</ul>${why.toVector ++ none}
<div class="folder-choice"><button type="button" id="folder-use" class="cdx-button cdx-button--action-progressive cdx-button--weight-primary" hx-vals="${sending(
        listing.at
      )}" hx-post="write/folder" hx-target="#folder-place" hx-swap="outerHTML">Use this folder</button>
<button type="button" class="cdx-button" popovertarget="folder-browser" popovertargetaction="hide">Cancel</button></div></div>"""

  /** The folder a button sends, as htmx reads it: it leaves out the value of a button in a form. */
  private def sending(folder: Path): String = ujson.Obj("at" -> folder.toString).render()

  private def goTo(path: Path, shown: String): Html =
    html"""<li><button type="button" class="cdx-button cdx-button--weight-quiet" hx-vals="${sending(
        path
      )}" hx-post="write/folders" hx-target="#folder-shown" hx-swap="outerHTML">$shown</button></li>"""

  private def valueOf(format: Format): String =
    Formats.collectFirst { case (`format`, value, _) => value }.getOrElse(format.toString)
