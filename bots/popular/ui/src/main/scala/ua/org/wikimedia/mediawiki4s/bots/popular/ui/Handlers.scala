package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.file.Path
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.popular.Field
import ua.org.wikimedia.mediawiki4s.bots.popular.review.Review
import ua.org.wikimedia.mediawiki4s.bots.ui.*
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The routes of the steps and the files the page loads: `GET` the page, `POST count`,
  * `POST count/stop`, `GET progress`, `GET progress/{mark}` (the poll, [[ProgressMark]]),
  * `POST review/{pageId}`, `POST flags`, `GET` and `POST cards`, `POST write`, `POST write/files`,
  * `POST write/folders` and `POST write/folder` (this computer's folders, [[Folders]]),
  * `GET download/…` ([[Downloads]]) and `GET assets/{file}`; with a `desk` also `GET publication`,
  * `POST publish/list`, `POST publish/cards` and `POST publish/confirm/{id}`, and when it has a
  * sign-in `GET account`, `GET account/{shown}` (nothing while that still stands), `POST sign-in`,
  * `POST sign-in/cancel` and `POST sign-out`; the other method of a route, and any method the
  * server does not answer there (through the guard), is answered 405 with the method it takes in
  * `Allow`; any other path 404. The form of a POST is read first, so a malformed one is 400
  * whatever the path.
  *
  * @param today
  *   the current day in UTC, whose views are not counted yet
  * @param cache
  *   the folder for the counted parts of the dumps
  * @param desk
  *   what publishes and who signs in; without it the page has neither
  */
final class Handlers(
    workspace: Workspace,
    today: () => LocalDate,
    cache: Path,
    desk: Option[Desk]
) extends Routes:

  /** The routes of a page that publishes nothing. */
  def this(workspace: Workspace, today: () => LocalDate, cache: Path) =
    this(workspace, today, cache, None)

  private val Ok = 200
  private val NotFound = 404
  private val NoContent = 204
  private val Conflict = 409

  /** Nothing for the page to swap. */
  private def unchanged = answered(NoContent, html"")
  private val Unprocessable = 422
  private val Script = "text/javascript; charset=utf-8"
  private val Style = "text/css; charset=utf-8"

  // Checked against their pins once, when the server starts.
  private val files: Map[String, Response] = Map(
    Assets.Htmx.file -> Response.asset(Script, Assets.bytes(Assets.Htmx)),
    Assets.Codex.file -> Response.asset(Style, Assets.bytes(Assets.Codex)),
    "page.css" -> Response.asset(Style, Assets.PageCss)
  )

  private val downloads = Downloads(workspace)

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
      case (Method.Get, Vector())                 => page
      case (Method.Post, Vector("count"))         => count(fields)
      case (Method.Post, Vector("count", "stop")) =>
        workspace.stop() // the page's next poll tells it
        unchanged
      case (Method.Get, Vector("progress"))          => answered(Ok, progressAnswer)
      case (Method.Get, Vector("progress", at))      => progressSince(at)
      case (Method.Post, Vector("review", id))       => decide(id, fields)
      case (Method.Get, Vector("cards"))             => answered(Ok, drawn(false))
      case (Method.Post, Vector("cards"))            => redraw(fields)
      case (Method.Post, Vector("flags"))            => flag(fields)
      case (Method.Post, Vector("write"))            => write(fields)
      case (Method.Post, Vector("write", "files"))   => writeFiles(fields)
      case (Method.Post, Vector("write", "folders")) =>
        answered(Ok, WritePage.folders(Folders.near(folderAsked(fields))))
      case (Method.Post, Vector("write", "folder"))                  => chooseFolder(fields)
      case (Method.Get, "download" +: file) if Downloads.named(file) => downloads(file)
      case (Method.Get, Vector("assets", file))                      =>
        files.getOrElse(file, Response.refused(NotFound, "not found"))
      case _ => desk.flatMap(desked(_, method, path, fields)).getOrElse(unrouted(path))

  /** What a path no route took is answered: 405 where another method does. */
  private def unrouted(path: Vector[String]): Response =
    val methods = allowed(path)
    if methods.isEmpty then Response.refused(NotFound, "not found")
    else Response.notAllowed(methods*)

  /** The routes of the account and the Publish step. */
  private def desked(
      at: Desk,
      method: Method,
      path: Vector[String],
      fields: Vector[(String, String)]
  ): Option[Response] =
    def signing(change: SignIn => Unit): Option[Response] =
      at.signIn.map { signIn =>
        change(signIn)
        answered(Ok, accountAnswer(at, signIn))
      }
    (method, path) match
      case (Method.Get, Vector("account"))                                    => signing(_ => ())
      case (Method.Get, Vector("account", shown)) if AccountPage.words(shown) =>
        at.signIn.map(signIn => accountSince(at, signIn, shown))
      case (Method.Post, Vector("sign-in"))           => signing(_.begin())
      case (Method.Post, Vector("sign-in", "cancel")) => signing(_.cancel())
      case (Method.Post, Vector("sign-out"))          => signing(_.signOut())
      case (Method.Get, Vector("publication"))        =>
        Some(answered(Ok, PublishPage.progress(at.publisher.state, None)))
      case (Method.Post, Vector("publish", "list")) =>
        Some(preview(at, PublishPage.Part.List, fields))
      case (Method.Post, Vector("publish", "cards")) =>
        Some(preview(at, PublishPage.Part.Cards, fields))
      case (Method.Post, Vector("publish", "confirm", id)) => Some(confirm(at, id))
      case _                                               => None

  /** The account, and once nothing is awaited the Publish step, which opens and closes with it. */
  private def accountAnswer(at: Desk, signIn: SignIn): Html =
    val account = signIn.state
    val publish = if AccountPage.awaited(account) then html"" else publishStep(at, true)
    html"${AccountPage.section(account)}$publish"

  /** The account for a page that shows it signed in, `shown` the word of its keeping: nothing while
    * that stands, the section alone for another keeping, so that a form being filled in stays.
    */
  private def accountSince(at: Desk, signIn: SignIn, shown: String): Response =
    val account = signIn.state
    account match
      case Account.SignedIn(_, Keeping.Asked)                                 => unchanged
      case Account.SignedIn(_, keeping) if AccountPage.word(keeping) == shown => unchanged
      case Account.SignedIn(_, _) => answered(Ok, AccountPage.section(account))
      case _                      => answered(Ok, accountAnswer(at, signIn))

  private def publishStep(at: Desk, oob: Boolean): Html =
    workspace.stage match
      case Stage.Counted(run) if at.ready => PublishPage.section(run, at.publisher.state, oob)
      case Stage.Counted(_)               =>
        val why = if at.signIn.isEmpty then PublishPage.NoSignIn else PublishPage.NoAccount
        PublishPage.waiting(why, oob)
      case _ => PublishPage.waiting(PublishPage.NoRun, oob)

  /** The publication under way and the form without refusals, or the form with why there is none:
    * 422 for refused settings, 409 for no account, no count, a list held back or another under way.
    */
  private def preview(
      at: Desk,
      part: PublishPage.Part,
      fields: Vector[(String, String)]
  ): Response =
    def form(refusals: Vector[(Field, String)], messages: Vector[String], oob: Boolean): Html =
      PublishPage.form(part, fields, refusals, messages, oob)
    val asked =
      if at.ready then at.publisher.preview(PublishPage.read(part, fields))
      else Left(PublishRefusal.Held(Vector(PublishPage.NoAccount)))
    asked match
      case Right(()) =>
        val clean = form(Vector.empty, Vector.empty, true)
        answered(Ok, html"${PublishPage.progress(at.publisher.state, None)}$clean")
      case Left(PublishRefusal.Held(why)) =>
        answered(Conflict, form(Vector.empty, why, false))
      case Left(PublishRefusal.Fields(refusals)) =>
        answered(Unprocessable, form(refusals, Vector.empty, false))

  private def confirm(at: Desk, id: String): Response =
    val refused =
      if at.ready then at.publisher.confirm(id).left.toOption else Some(PublishPage.NoAccount)
    answered(
      if refused.isEmpty then Ok else Conflict,
      PublishPage.progress(at.publisher.state, refused)
    )

  def allowed(path: Vector[String]): Vector[Method] =
    path match
      case Vector() | Vector("progress") | Vector("progress" | "assets", _) =>
        Vector(Method.Get)
      case Vector("cards") => Vector(Method.Get, Method.Post)
      case Vector("count") | Vector("count", "stop") | Vector("review", _) | Vector("flags") |
          Vector("write") | Vector("write", "files" | "folders" | "folder") =>
        Vector(Method.Post)
      case "download" +: file if Downloads.named(file) => Vector(Method.Get)
      case _ => desk.fold(Vector.empty)(deskAllowed(_, path))

  private def deskAllowed(at: Desk, path: Vector[String]): Vector[Method] =
    path match
      case Vector("account") if at.signIn.nonEmpty => Vector(Method.Get)
      case Vector("account", shown) if at.signIn.nonEmpty && AccountPage.words(shown) =>
        Vector(Method.Get)
      case Vector("sign-in") | Vector("sign-in", "cancel") | Vector("sign-out")
          if at.signIn.nonEmpty =>
        Vector(Method.Post)
      case Vector("publication") => Vector(Method.Get)
      case Vector("publish", "list" | "cards") | Vector("publish", "confirm", _) =>
        Vector(Method.Post)
      case _ => Vector.empty

  private def answered(status: Int, markup: Html): Response = Response.html(status, markup.text)

  private def progress(now: Snapshot): Html = Pages.progress(now.stage, now.lines, workspace.time)

  /** The progress, and once a count has ended its review, the cards' placeholder and the Write
    * step, out of band: the last poll of a count fills the steps below it without waiting for the
    * cards' fonts and logos, which the placeholder asks for itself. All of it is read from one
    * snapshot, so the poll that stops polling is the one that brings the review.
    */
  private def progressAnswer: Html =
    val now = workspace.snapshot
    html"${progress(now)}${ended(now)}"

  /** The progress for a page that shows the lines `mark` tells of: the status, the lines the page
    * lacks and, once no count runs, the button for another, with an ended count's steps and tabs.
    */
  private def progressSince(mark: String): Response =
    val now = workspace.snapshot
    val lines = ProgressMark.added(mark, now.lines).fold(Pages.allLines(now.lines))(Pages.newLines)
    val status = Pages.progressStatus(now.stage, now.lines, workspace.time)
    val rest = now.stage match
      case Stage.Counting(_) => html""
      case Stage.Counted(_) => html"${Pages.countButton(false, true)}${Pages.opened(desk.nonEmpty)}"
      case _                => Pages.countButton(false, true)
    answered(Ok, html"$status$lines${ended(now)}$rest")

  /** The steps below the progress of an ended count, out of band; nothing before. */
  private def ended(now: Snapshot): Html =
    now.stage match
      case Stage.Counted(run) =>
        val reviewed = review(run, now.unsaved, true)
        val publish = desk.toVector.map(publishStep(_, true))
        html"$reviewed${cardsStep(run, true)}${writeStep(run, true)}$publish"
      case _ => html""

  private def writeStep(run: CountedRun, oob: Boolean): Html =
    val fields = WritePage.defaults(run, workspace.folder)
    WritePage.section(
      Some(run),
      fields,
      Vector.empty,
      heldBack(run),
      Vector.empty,
      Vector.empty,
      oob
    )

  /** The cards drawn, loading the fonts and logos the first time, or why there are none. */
  private def drawn(oob: Boolean): Html = Pages.drawings(workspace.previews, oob)

  private def review(run: CountedRun, unsaved: Option[String], oob: Boolean): Html =
    val limits = Pages.flagForm(RunForm.flagFields(run.options))
    Pages.review(run.table, run.reviewPath, summary(run, unsaved, false), limits, oob)

  private def summary(run: CountedRun, unsaved: Option[String], oob: Boolean): Html =
    val reviewed = run.reviewed
    Pages.summary(
      Review.notes(reviewed, run.options.selection),
      reviewed.shortBy,
      run.conflicts,
      unsaved,
      oob
    )

  /** What a change of the review changes elsewhere, out of band: the summary and whether the list
    * is held back from being written.
    */
  private def told(run: CountedRun): Html =
    html"${summary(run, workspace.unsaved, true)}${WritePage.held(heldBack(run), true)}"

  /** Why the review of `run` holds its list back, empty when it does not. */
  private def heldBack(run: CountedRun): Vector[String] =
    Workspace.held(run, run.reviewed).getOrElse(Vector.empty)

  private def cardsStep(run: CountedRun, oob: Boolean): Html =
    Pages.cards(Pages.cardForm(RunForm.cardFields(run.options)), oob)

  /** The cards drawn with the settings of the form, which stays as it is, or why they were refused
    * (422); 409 while a count runs or before one has ended.
    */
  private def redraw(fields: Vector[(String, String)]): Response =
    workspace.adjust(RunForm.withCards(fields)) match
      case Right(_) =>
        answered(
          Ok,
          html"${drawn(false)}${Pages.settingsMessage("cards", true)}"
        )
      case Left(why) => notAdjusted(why)

  /** The review's table with the flags the limits of the form give, which stays as it is, and the
    * summary and the cards, whose list the flags change; or why the limits were refused (422); 409
    * while a count runs or before one has ended.
    */
  private def flag(fields: Vector[(String, String)]): Response =
    workspace.adjust(RunForm.withFlags(fields)) match
      case Right(run) =>
        val cleared = Pages.settingsMessage("flags", true)
        answered(Ok, html"${Pages.reviewTable(run.table)}${told(run)}$cleared${drawn(true)}")
      case Left(why) => notAdjusted(why)

  /** The answer to refused settings, for the message below them. */
  private def notAdjusted(why: WriteRefusal): Response = why match
    case WriteRefusal.Fields(refusals) =>
      val texts = refusals.map((_, text) => Pages.refusal(text))
      answered(Unprocessable, Html.join(texts.distinctBy(_.text)))
    case WriteRefusal.NoRun(text) => answered(Conflict, Pages.refusal(text))
    case WriteRefusal.Held(_)     => answered(Conflict, Pages.refusal(Workspace.NoCount))

  private def counting(stage: Stage): Boolean = stage match
    case Stage.Counting(_) => true
    case _                 => false

  private def page: Response =
    val now = workspace.snapshot
    val form = Pages.form(RunForm.defaults(today()), Vector.empty, None, counting(now.stage))
    val account = Html.join(desk.flatMap(_.signIn).map(found => AccountPage.section(found.state)))
    val publish = Html.join(desk.map(publishStep(_, false)))
    val (reviewed, cards, write) = now.stage match
      case Stage.Counted(run) =>
        (review(run, now.unsaved, false), cardsStep(run, false), writeStep(run, false))
      case _ => (Pages.noReview, Pages.noCards, WritePage.waiting)
    val open = now.stage match
      case Stage.Idle                                          => Step.Run
      case Stage.Counting(_) | Stage.Failed(_) | Stage.Stopped => Step.Progress
      case Stage.Counted(_)                                    => Step.Review
    answered(
      Ok,
      Pages.page(now.stage, open, account, form, progress(now), reviewed, cards, write, publish)
    )

  /** The decision on the page `id` names, answered out of band with the review's message cleared,
    * the summary and the cards; a page id that is not a whole positive number, or not counted, is
    * 404. The answer has no table row: a browser that reads one first takes what follows for a part
    * of a table, where it closes a form before its fields.
    */
  private def decide(id: String, fields: Vector[(String, String)]): Response =
    val pageId =
      Option.when(id.nonEmpty && id.forall(c => c >= '0' && c <= '9'))(id).flatMap(_.toLongOption)
    pageId.filter(_ > 0).map(PageId(_)) match
      case None         => answered(NotFound, Pages.refusal(Workspace.NotInCount))
      case Some(chosen) =>
        val leaveOut = Form.value(fields, "leave_out").isDefined
        val why = Form.value(fields, "reason")
        val cardName = Form.value(fields, "card_name")
        workspace.decide(chosen, leaveOut, why, cardName) match
          case Right(run) =>
            val cleared = Pages.reviewMessage(true)
            answered(Ok, html"$cleared${told(run)}${drawn(true)}")
          case Left(Workspace.NotInCount) =>
            answered(NotFound, Pages.refusal(Workspace.NotInCount))
          case Left(why) => answered(Conflict, Pages.refusal(why))

  /** The progress of the count started, or the form with why it was not: 409 while a count runs or
    * a decision or write is being saved, 422 for refused fields or a table that cannot be read.
    */
  private def count(fields: Vector[(String, String)]): Response =
    def form(refusals: Vector[(Field, String)], message: Option[String]): Html =
      Pages.form(fields, refusals, message, counting(workspace.stage))
    RunForm.options(fields, today(), cache) match
      case Left(refusals)           => answered(Unprocessable, form(refusals, None))
      case Right((options, review)) =>
        workspace.count(options, review) match
          case Right(()) =>
            val opened = Pages.steps(workspace.stage, Step.Progress, desk.nonEmpty, true)
            answered(
              Ok,
              html"$progressAnswer${Pages.taken(fields, counting(workspace.stage))}$opened"
            )
          case Left(busy @ (Workspace.Running | Workspace.Saving)) =>
            answered(Conflict, form(Vector.empty, Some(busy)))
          case Left(why) =>
            answered(Unprocessable, form(Vector(Field.ReviewIn -> why), None))

  /** The Write step with what the write wrote, or with why it wrote nothing: 409 while a count runs
    * or before one has ended, 422 for refused fields or a list the review holds back.
    */
  private def write(fields: Vector[(String, String)]): Response =
    val run = workspace.stage match
      case Stage.Counted(found) => Some(found)
      case _                    => None
    def step(refusals: Vector[WritePage.Refusal], messages: Vector[String], lines: Vector[String]) =
      val held = run.fold(Vector.empty)(heldBack)
      WritePage.section(run, fields, refusals, held, messages, lines, false)
    WritePage.read(fields) match
      case Left(refusals) =>
        answered(Unprocessable, step(refusals, Vector.empty, Vector.empty))
      case Right(asked) =>
        workspace.write(asked.format, asked.folder, asked.copy) match
          case Right(lines) =>
            val summed = run.toVector.map(summary(_, workspace.unsaved, true))
            answered(Ok, html"${step(Vector.empty, Vector.empty, lines)}$summed")
          case Left(WriteRefusal.NoRun(why)) =>
            answered(Conflict, step(Vector.empty, Vector(why), Vector.empty))
          case Left(WriteRefusal.Fields(refusals)) =>
            val atFolder = refusals.map((_, text) => "folder" -> text)
            answered(Unprocessable, step(atFolder.distinct, Vector.empty, Vector.empty))
          case Left(WriteRefusal.Held(why)) => // of the run the write saw, maybe newer than `run`
            val none = Vector.empty
            answered(Unprocessable, WritePage.section(run, fields, none, why, none, none, false))

  /** The files as the form's format names them; 422 for an unknown one, 409 without a count. */
  private def writeFiles(fields: Vector[(String, String)]): Response =
    (WritePage.asked(fields), workspace.stage) match
      case (Left((_, why)), _)                 => answered(Unprocessable, Pages.refusal(why))
      case (Right(format), Stage.Counted(run)) => answered(Ok, WritePage.files(run, format))
      case _ => answered(Conflict, Pages.refusal(Workspace.CountFirst))

  /** The folder a button names, else the one in the field. */
  private def folderAsked(fields: Vector[(String, String)]): String =
    Form.value(fields, "at").getOrElse(RunForm.value(fields, "folder"))

  /** The folder's field with the one chosen, which is remembered. */
  private def chooseFolder(fields: Vector[(String, String)]): Response =
    val chosen = Folders.near(folderAsked(fields)).at
    workspace.choose(chosen)
    answered(Ok, WritePage.folderPlace(chosen.toString, Vector.empty))
