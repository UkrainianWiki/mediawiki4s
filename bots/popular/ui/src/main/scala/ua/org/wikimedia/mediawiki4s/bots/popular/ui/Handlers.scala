package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.file.Path
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.popular.Field
import ua.org.wikimedia.mediawiki4s.bots.popular.review.Review
import ua.org.wikimedia.mediawiki4s.bots.ui.{Method, Request, Response, Routes}
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The routes of the five steps and the files the page loads: `GET` the page, `POST count`,
  * `GET progress`, `POST review/{pageId}`, `GET cards`, `POST write` and `GET assets/{file}`; the
  * other method of a route, and any method the server does not answer there (through the guard), is
  * answered 405 with the method it takes in `Allow`; any other path 404. The form of a POST is read
  * first, so a malformed one is 400 whatever the path.
  *
  * @param today
  *   the current day in UTC, whose views are not counted yet
  * @param cache
  *   the folder for the counted parts of the dumps
  */
final class Handlers(workspace: Workspace, today: () => LocalDate, cache: Path) extends Routes:

  private val Ok = 200
  private val NotFound = 404
  private val Conflict = 409
  private val Unprocessable = 422
  private val Script = "text/javascript; charset=utf-8"
  private val Style = "text/css; charset=utf-8"

  // Checked against their pins once, when the server starts.
  private val files: Map[String, Response] = Map(
    Assets.Htmx.file -> Response.asset(Script, Assets.bytes(Assets.Htmx)),
    Assets.Codex.file -> Response.asset(Style, Assets.bytes(Assets.Codex)),
    "page.css" -> Response.asset(Style, Assets.PageCss)
  )

  def apply(request: Request): Response =
    posted(request).map(route(request.method, request.path, _)).merge

  /** The fields of a POST's form; none for the other methods. */
  private def posted(request: Request): Either[Response, Vector[(String, String)]] =
    request.method match
      case Method.Post             => Form.fields(request)
      case Method.Get | Method.Put => Right(Vector.empty)

  private def route(
      method: Method,
      path: Vector[String],
      fields: Vector[(String, String)]
  ): Response =
    (method, path) match
      case (Method.Get, Vector())               => page
      case (Method.Post, Vector("count"))       => count(fields)
      case (Method.Get, Vector("progress"))     => answered(Ok, progressAnswer)
      case (Method.Post, Vector("review", id))  => decide(id, fields)
      case (Method.Get, Vector("cards"))        => answered(Ok, drawn)
      case (Method.Post, Vector("write"))       => write(fields)
      case (Method.Get, Vector("assets", file)) =>
        files.getOrElse(file, Response.refused(NotFound, "not found"))
      case (_, path) =>
        val methods = allowed(path)
        if methods.isEmpty then Response.refused(NotFound, "not found")
        else Response.notAllowed(methods*)

  def allowed(path: Vector[String]): Vector[Method] =
    path match
      case Vector() | Vector("progress") | Vector("cards") | Vector("assets", _) =>
        Vector(Method.Get)
      case Vector("count") | Vector("review", _) | Vector("write") => Vector(Method.Post)
      case _                                                       => Vector.empty

  private def answered(status: Int, markup: Html): Response = Response.html(status, markup.text)

  private def progress(now: Snapshot): Html = Pages.progress(now.stage, now.lines)

  /** The progress, and once a count has ended its review, the cards' placeholder and the Write
    * step, out of band: the last poll of a count fills the steps below it without waiting for the
    * cards' fonts and logos, which the placeholder asks for itself. All of it is read from one
    * snapshot, so the poll that stops polling is the one that brings the review.
    */
  private def progressAnswer: Html =
    val now = workspace.snapshot
    now.stage match
      case Stage.Counted(run) =>
        val reviewed = review(run, now.unsaved, true)
        html"${progress(now)}$reviewed${Pages.drawing(true)}${writeStep(run, true)}"
      case _ => progress(now)

  private def writeStep(run: CountedRun, oob: Boolean): Html =
    WritePage.section(WritePage.defaults(run), Vector.empty, Vector.empty, Vector.empty, oob)

  /** The Cards step drawn: the previews of an ended count, loading the fonts and logos the first
    * time; before a count has ended, the step's placeholder.
    */
  private def drawn: Html =
    workspace.stage match
      case Stage.Counted(_) => cards(false)
      case _                => Pages.noCards

  private def review(run: CountedRun, unsaved: Option[String], oob: Boolean): Html =
    Pages.review(run.table, summary(run, unsaved, oob), oob)

  private def summary(run: CountedRun, unsaved: Option[String], oob: Boolean): Html =
    val reviewed = run.reviewed
    Pages.summary(
      Review.notes(reviewed, run.options.selection),
      reviewed.shortBy,
      run.conflicts,
      unsaved,
      oob
    )

  private def cards(oob: Boolean): Html = Pages.cards(workspace.previews, oob)

  private def page: Response =
    val form = Pages.form(RunForm.defaults(today()), Vector.empty, None)
    val now = workspace.snapshot
    val whole = now.stage match
      case Stage.Counted(run) =>
        val reviewed = review(run, now.unsaved, false)
        Pages.page(form, progress(now), reviewed, Pages.drawing(false), writeStep(run, false))
      case _ => Pages.page(form, progress(now), Pages.noReview, Pages.noCards, WritePage.waiting)
    answered(Ok, whole)

  /** The decision on the page `id` names, answered with its row as saved (which the page does not
    * swap in: the person may be typing in it) and, out of band, the review's message cleared, the
    * summary and the cards; a page id that is not a whole positive number, or not counted, is 404.
    */
  private def decide(id: String, fields: Vector[(String, String)]): Response =
    val pageId =
      Option.when(id.nonEmpty && id.forall(c => c >= '0' && c <= '9'))(id).flatMap(_.toLongOption)
    pageId.filter(_ > 0).map(PageId(_)) match
      case None         => answered(NotFound, Pages.refusal(Workspace.NotInCount))
      case Some(chosen) =>
        val leaveOut = Form.value(fields, "leave_out")
        val cardName = Form.value(fields, "card_name")
        workspace.decide(chosen, leaveOut, cardName) match
          case Right(run) =>
            val row = Html.join(run.table.filter(_.pageId.contains(chosen)).map(Pages.row))
            val cleared = Pages.reviewMessage(true)
            answered(
              Ok,
              html"$row$cleared${summary(run, workspace.unsaved, true)}${cards(true)}"
            )
          case Left(Workspace.NotInCount) =>
            answered(NotFound, Pages.refusal(Workspace.NotInCount))
          case Left(why) => answered(Conflict, Pages.refusal(why))

  /** The progress of the count started, or the form with why it was not: 409 while a count runs or
    * a decision or write is being saved, 422 for refused fields or a table that cannot be read.
    */
  private def count(fields: Vector[(String, String)]): Response =
    RunForm.options(fields, today(), cache) match
      case Left(refusals)           => answered(Unprocessable, Pages.form(fields, refusals, None))
      case Right((options, review)) =>
        workspace.count(options, review) match
          case Right(()) => answered(Ok, html"$progressAnswer${Pages.taken(fields)}")
          case Left(busy @ (Workspace.Running | Workspace.Saving)) =>
            answered(Conflict, Pages.form(fields, Vector.empty, Some(busy)))
          case Left(why) =>
            answered(Unprocessable, Pages.form(fields, Vector(Field.ReviewIn -> why), None))

  /** The Write step with what the write wrote, or with why it wrote nothing: 409 while a count runs
    * or before one has ended, 422 for refused fields or a list the review holds back.
    */
  private def write(fields: Vector[(String, String)]): Response =
    def step(refusals: Vector[WritePage.Refusal], messages: Vector[String], lines: Vector[String]) =
      WritePage.section(fields, refusals, messages, lines, false)
    WritePage.read(fields) match
      case Left(refusals) =>
        answered(Unprocessable, step(refusals, Vector.empty, Vector.empty))
      case Right(asked) =>
        workspace.write(asked.format, asked.list, asked.cards, asked.table) match
          case Right(lines) => answered(Ok, step(Vector.empty, Vector.empty, lines))
          case Left(WriteRefusal.NoRun(why)) =>
            answered(Conflict, step(Vector.empty, Vector(why), Vector.empty))
          case Left(WriteRefusal.Fields(refusals)) =>
            val byName = refusals.map((field, text) => WritePage.fieldName(field) -> text)
            answered(Unprocessable, step(byName.distinct, Vector.empty, Vector.empty))
          case Left(WriteRefusal.Held(why)) =>
            answered(Unprocessable, step(Vector.empty, why, Vector.empty))
