package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.file.Path
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.popular.Field

/** The routes of the Run and Progress steps and the files the page loads: `GET` the page, `POST
  * count`, `GET progress` and `GET assets/{file}`; the other method of a route is answered 405, any
  * other path 404.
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
      case (Method.Get, Vector("progress"))     => Response.page(Ok, progress)
      case (Method.Get, Vector("assets", file)) =>
        files.getOrElse(file, Response.refused(NotFound, "not found"))
      case (_, Vector() | Vector("count") | Vector("progress") | Vector("assets", _)) =>
        Response.refused(NotAllowed, "this address takes the other method")
      case _ => Response.refused(NotFound, "not found")

  private def progress: Html = Pages.progress(workspace.stage, workspace.lines)

  private def page: Response =
    Response.page(
      Ok,
      Pages.page(Pages.form(RunForm.defaults(today()), Vector.empty, None), progress)
    )

  /** The progress of the count started, or the form with why it was not. */
  private def count(fields: Vector[(String, String)]): Response =
    RunForm.options(fields, today(), cache) match
      case Left(refusals) => Response.page(Unprocessable, Pages.form(fields, refusals, None))
      case Right((options, review)) =>
        workspace.count(options, review) match
          case Right(())               => Response.page(Ok, html"$progress${Pages.taken(fields)}")
          case Left(Workspace.Running) =>
            Response.page(Conflict, Pages.form(fields, Vector.empty, Some(Workspace.Running)))
          case Left(why) =>
            Response.page(Unprocessable, Pages.form(fields, Vector(Field.ReviewIn -> why), None))
