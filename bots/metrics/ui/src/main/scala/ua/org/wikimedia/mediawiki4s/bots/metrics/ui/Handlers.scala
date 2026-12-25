package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.file.Path
import java.time.Instant
import java.util.Locale

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Engine, Labels, Options}
import ua.org.wikimedia.mediawiki4s.bots.ui.{Method, Request, Response, Routes}
import ua.org.wikimedia.mediawiki4s.tables.ReadError
import upickle.default.Writer

import Api.given

/** The routes of the API, all under `api`; what none of them matches is asked of `assets`. A route
  * takes one method and answers any other with 405. A request that changes something must be
  * `application/json`, so that no form of another site can send it. Every answer of the API is
  * JSON, a refusal a [[Refusal]] that holds no path, and only `GET api/names/{file}` names
  * accounts.
  *
  * @param cannotCount
  *   why no count can be started, when none can
  * @param now
  *   the time, for the current year
  */
final class Handlers(
    project: ProjectFolder,
    workspace: Workspace,
    cannotCount: Option[String],
    now: () => Instant,
    assets: Assets
) extends Routes:
  import Handlers.*

  def apply(request: Request): Response =
    route(request.path) match
      case Some(found) =>
        if request.method == found.method then found.answer(request)
        else notAllowed(found.method)
      case None =>
        assets.file(request.path) match
          case Some(file) if request.method == Method.Get => file
          case Some(_)                                    => notAllowed(Method.Get)
          case None => refused(NotFound, "there is nothing at this address")

  def allowed(path: Vector[String]): Vector[Method] =
    route(path)
      .map(_.method)
      .orElse(assets.file(path).map(_ => Method.Get))
      .toVector

  /** `error` as the page shows it: the role of its file, its name as [[ProblemView]] has it, and
    * the page's words where the engine's are for the command line. `out` is the folder of the
    * year's report.
    */
  private[ui] def problem(error: ReadError, out: Path): ProblemView =
    val file = Path.of(error.file)
    val bare = Option(file.getFileName).fold("")(_.toString)
    val inReport = file.toAbsolutePath.startsWith(out)
    def inFolder = if inReport then ProblemView.Report else ProblemView.Other
    val (role, name) = project
      .roleOf(file)
      .map(role => role.id -> bare)
      .orElse(project.accountsName(file).map(ProblemView.Names -> _))
      .getOrElse(inFolder -> bare)
    val message = error.message match
      case Engine.WouldWriteOver => ProblemView.WouldWriteOver
      case Engine.WouldLose      => ProblemView.WouldLose
      case other                 => other
    // The project's folder needs no telling, and the report's own folder lies there.
    val folder = Option
      .when(role == ProblemView.Report)(out.getParent.relativize(file.toAbsolutePath).getParent)
      .flatMap(Option(_))
      .map(_.iterator.asScala.mkString("/"))
    ProblemView(role, name, folder, error.line, error.column, message)

  private def route(path: Vector[String]): Option[Route] =
    path match
      case Vector("api", "project")             => Some(Route(Method.Get, _ => answered(Ok, view)))
      case Vector("api", "project", "settings") => Some(Route(Method.Put, save))
      case Vector("api", "documents", role)     => Some(Route(Method.Get, _ => document(role)))
      case Vector("api", "names", file)         => Some(Route(Method.Get, _ => names(file)))
      case Vector("api", "check")               => Some(Route(Method.Post, check))
      case Vector("api", "runs")                => Some(Route(Method.Post, start))
      case Vector("api", "runs", "current")     =>
        Some(Route(Method.Get, _ => answered(Ok, workspace.view)))
      case Vector("api", "runs", "current", "stop") => Some(Route(Method.Post, stop))
      case _                                        => None

  private def view: ProjectView =
    ProjectView(
      project.name,
      project.settings,
      Labels.Languages,
      Role.values.toVector.map(role => FileView(role.id, role.file, project.has(role))),
      project.yearsOffered(now()),
      project.reports,
      cannotCount,
      project.settingsProblem
    )

  private def save(request: Request): Response =
    changing(request)(Api.settings) { settings =>
      workspace.saving(project.save(settings)) match
        case None            => refused(Conflict, Busy)
        case Some(Left(why)) => refused(Unprocessable, why)
        case Some(Right(())) => answered(Ok, view)
    }

  private def document(id: String): Response =
    val found = for
      role <- Role.values.find(_.id == id)
      table <- project.table(role)
    yield DocumentView(role.id, role.file, table.columns, table.rows)
    found.fold(refused(NotFound, "there is no such table, or it cannot be read"))(answered(Ok, _))

  private def names(file: String): Response =
    project.names(file) match
      case NamesFile.Found(text) => answered(Ok, NamesView(file, text))
      case NamesFile.Elsewhere   =>
        refused(Forbidden, "the file is not inside the project's folder, so it is not opened")
      case NamesFile.ByWholePath =>
        refused(
          Forbidden,
          "the register names the file by a whole path: name it by a path relative to the " +
            "project's folder"
        )
      case NamesFile.Missing =>
        refused(NotFound, "there is no such list of names, or it cannot be read")

  /** The problems of a year's files. Any year is taken: the engine says what is wrong with one. */
  private def check(request: Request): Response =
    changing(request)(Api.checkRequest) { asked =>
      // A check asks no wiki, so how a count would use answers and history files says nothing.
      project.options(asked.year, keep = false, history = true) match
        case Left(why)      => refused(Unprocessable, why)
        case Right(options) => answered(Ok, checked(options))
    }

  private def checked(options: Options): CheckView =
    val problems = Engine.check(options).map(problem(_, options.out))
    val differences = options.out.resolve(Engine.DifferencesFile)
    val notUsed =
      project.notUsed.map(of => NotUsedView(of.files.map(_.file), of.missing.map(_.file)))
    CheckView(problems, Engine.lastDifferences(options.out).exists(_ != differences), notUsed)

  private def start(request: Request): Response =
    changing(request)(Api.runRequest) { asked =>
      startable(asked) match
        case Left(why)      => refused(Unprocessable, why)
        case Right(options) =>
          if workspace.start(options) then answered(Accepted, workspace.view)
          else refused(Conflict, Busy)
    }

  /** What the count asked for is given, or why it cannot start. */
  private def startable(asked: RunRequest): Either[String, Options] =
    for
      _ <- cannotCount.toLeft(())
      _ <- Either.cond(
        project.yearsOffered(now()).contains(asked.year),
        (),
        s"the project has no year ${asked.year.toString} to count"
      )
      options <- project.options(asked.year, asked.keep, asked.history)
    yield options

  /** A stop takes no body. */
  private def stop(request: Request): Response =
    changing(request)(_ => Some(())) { _ =>
      if workspace.stop() then answered(Ok, workspace.view)
      else refused(Conflict, "no count runs, or its report is being written")
    }

  /** What `act` answers to the body that `read` takes of a changing request. */
  private def changing[A](request: Request)(read: Vector[Byte] => Option[A])(
      act: A => Response
  ): Response =
    if !isJson(request.contentType) then refused(UnsupportedType, s"the request must be $JsonType")
    else
      read(request.body).fold(refused(BadRequest, "the request's body is not what is asked"))(act)

object Handlers:

  private val Ok = 200
  private val Accepted = 202
  private val BadRequest = 400
  private val Forbidden = 403
  private val NotFound = 404
  private val MethodNotAllowed = 405
  private val Conflict = 409
  private val UnsupportedType = 415
  private val Unprocessable = 422

  private val JsonType = "application/json"
  private val Busy = "a count is running, or something is being saved"

  /** A route of the API: the one method it takes, and its answer. */
  private final case class Route(method: Method, answer: Request => Response)

  private def answered[A: Writer](status: Int, view: A): Response =
    Response.json(status, Api.text(view))

  private def refused(status: Int, why: String): Response = answered(status, Refusal(why))

  private def notAllowed(method: Method): Response =
    refused(MethodNotAllowed, s"this address takes only ${method.wire}")
      .copy(headers = Vector("Allow" -> method.wire))

  /** Whether the media type of a `Content-Type`, its parameters left out, is JSON's. */
  private def isJson(contentType: Option[String]): Boolean =
    contentType.exists(_.takeWhile(_ != ';').trim.toLowerCase(Locale.ROOT) == JsonType)
