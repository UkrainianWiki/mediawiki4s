package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.file.Path
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.popular.Field
import ua.org.wikimedia.mediawiki4s.bots.popular.review.Review
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The routes of the five steps and the files the page loads: `GET` the page, `POST count`,
  * `GET progress`, `POST review/{pageId}`, `GET cards`, `POST write` and `GET assets/{file}`; the
  * other method of a route is answered 405, any other path 404.
  *
  * @param today
  *   the current day in UTC, whose views are not counted yet
  * @param cache
  *   the folder for the counted parts of the dumps
  */
final class Handlers(workspace: Workspace, today: () => LocalDate, cache: Path) extends Routes:

  private val Ok = 200
  private val NotFound = 404
  private val NotAllowed = 405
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
    (request.method, request.path) match
      case (Method.Get, Vector())               => page
      case (Method.Post, Vector("count"))       => count(request.fields)
      case (Method.Get, Vector("progress"))     => Response.page(Ok, progressAnswer)
      case (Method.Post, Vector("review", id))  => decide(id, request)
      case (Method.Get, Vector("cards"))        => Response.page(Ok, drawn)
      case (Method.Post, Vector("write"))       => write(request.fields)
      case (Method.Get, Vector("assets", file)) =>
        files.getOrElse(file, Response.refused(NotFound, "not found"))
      case (
            _,
            Vector() | Vector("count") | Vector("progress") | Vector("review", _) |
            Vector("cards") | Vector("write") | Vector("assets", _)
          ) =>
        Response.refused(NotAllowed, "this address takes the other method")
      case _ => Response.refused(NotFound, "not found")

  private def progress: Html = Pages.progress(workspace.stage, workspace.lines)

  /** The progress, and once a count has ended its review, the cards' placeholder and the Write
    * step, out of band: the last poll of a count fills the steps below it without waiting for the
    * cards' fonts and logos, which the placeholder asks for itself.
    */
  private def progressAnswer: Html =
    workspace.stage match
      case Stage.Counted(run) =>
        html"$progress${review(run, true)}${Pages.drawing(true)}${writeStep(run, true)}"
      case _ => progress

  private def writeStep(run: CountedRun, oob: Boolean): Html =
    WritePage.section(WritePage.defaults(run), Vector.empty, Vector.empty, Vector.empty, oob)

  /** The Cards step drawn: the previews of an ended count, loading the fonts and logos the first
    * time; before a count has ended, the step's placeholder.
    */
  private def drawn: Html =
    workspace.stage match
      case Stage.Counted(_) => cards(false)
      case _                => Pages.noCards

  private def review(run: CountedRun, oob: Boolean): Html =
    Pages.review(run.table, summary(run, oob), oob)

  private def summary(run: CountedRun, oob: Boolean): Html =
    val reviewed = run.reviewed
    Pages.summary(
      Review.notes(reviewed, run.options.selection),
      reviewed.shortBy,
      run.conflicts,
      workspace.unsaved,
      oob
    )

  private def cards(oob: Boolean): Html = Pages.cards(workspace.previews, oob)

  private def page: Response =
    val form = Pages.form(RunForm.defaults(today()), Vector.empty, None)
    val whole = workspace.stage match
      case Stage.Counted(run) =>
        Pages.page(form, progress, review(run, false), Pages.drawing(false), writeStep(run, false))
      case _ => Pages.page(form, progress, Pages.noReview, Pages.noCards, WritePage.waiting)
    Response.page(Ok, whole)

  /** The decision on the page `id` names, answered with its row and, out of band, the summary and
    * the cards; a page id that is not a whole positive number, or not counted, is 404.
    */
  private def decide(id: String, request: Request): Response =
    val pageId =
      Option.when(id.nonEmpty && id.forall(c => c >= '0' && c <= '9'))(id).flatMap(_.toLongOption)
    pageId.filter(_ > 0).map(PageId(_)) match
      case None         => Response.page(NotFound, Pages.refusal(Workspace.NotInCount))
      case Some(chosen) =>
        workspace.decide(chosen, request.field("leave_out"), request.field("card_name")) match
          case Right(run) =>
            val row = Html.join(run.table.filter(_.pageId.contains(chosen)).map(Pages.row))
            Response.page(Ok, html"$row${summary(run, true)}${cards(true)}")
          case Left(Workspace.NotInCount) =>
            Response.page(NotFound, Pages.refusal(Workspace.NotInCount))
          case Left(why) => Response.page(Conflict, Pages.refusal(why))

  /** The progress of the count started, or the form with why it was not. */
  private def count(fields: Vector[(String, String)]): Response =
    RunForm.options(fields, today(), cache) match
      case Left(refusals) => Response.page(Unprocessable, Pages.form(fields, refusals, None))
      case Right((options, review)) =>
        workspace.count(options, review) match
          case Right(()) => Response.page(Ok, html"$progressAnswer${Pages.taken(fields)}")
          case Left(Workspace.Running) =>
            Response.page(Conflict, Pages.form(fields, Vector.empty, Some(Workspace.Running)))
          case Left(why) =>
            Response.page(Unprocessable, Pages.form(fields, Vector(Field.ReviewIn -> why), None))

  /** The Write step with what the write wrote, or with why it wrote nothing: 409 while a count runs
    * or before one has ended, 422 for refused fields or a list the review holds back.
    */
  private def write(fields: Vector[(String, String)]): Response =
    def step(refusals: Vector[WritePage.Refusal], messages: Vector[String], lines: Vector[String]) =
      WritePage.section(fields, refusals, messages, lines, false)
    WritePage.read(fields) match
      case Left(refusals) =>
        Response.page(Unprocessable, step(refusals, Vector.empty, Vector.empty))
      case Right(asked) =>
        workspace.write(asked.format, asked.list, asked.cards, asked.table) match
          case Right(lines) => Response.page(Ok, step(Vector.empty, Vector.empty, lines))
          case Left(WriteRefusal.NoRun(why)) =>
            Response.page(Conflict, step(Vector.empty, Vector(why), Vector.empty))
          case Left(WriteRefusal.Fields(refusals)) =>
            val byName = refusals.map((field, text) => WritePage.fieldName(field) -> text)
            Response.page(Unprocessable, step(byName.distinct, Vector.empty, Vector.empty))
          case Left(WriteRefusal.Held(why)) =>
            Response.page(Unprocessable, step(Vector.empty, why, Vector.empty))
