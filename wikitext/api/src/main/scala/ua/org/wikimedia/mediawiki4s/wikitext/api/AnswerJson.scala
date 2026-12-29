package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.Instant
import java.time.temporal.ChronoUnit

import ua.org.wikimedia.mediawiki4s.title.SiteInfo
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, Problem, Protocols}

/** Puts the parts of an answer together as MediaWiki's `ApiMain` and `ApiErrorFormatter` do. */
final private[api] class AnswerJson(site: SiteInfo.General, protocols: Protocols):

  import AnswerJson.*

  /** The answer to `read` at the time `now`: `told`, by the name of the action, or an error. */
  def of(
      read: Read,
      now: Instant,
      warnings: Vector[ApiWarning],
      outcome: Either[ApiFailure, (String, Told)]
  ): ujson.Obj =
    val answer = ujson.Obj()
    outcome.left.foreach(failure => answer.value ++= error(failure, read.form).value)
    if warnings.nonEmpty then answer("warnings") = warningsOf(warnings, read.form)
    answer.value ++= extras(read.extras, now).value
    outcome.foreach((action, told) => answer(action) = told.json(read.form.isOld))
    answer

  private def extras(extras: Extras, now: Instant): ujson.Obj =
    val out = ujson.Obj()
    extras.requestId.foreach(out("requestid") = _)
    if extras.hasTime then out("curtimestamp") = now.truncatedTo(ChronoUnit.SECONDS).toString
    if extras.hasLanguages then
      out("uselang") = extras.language.filterNot(OfWiki).getOrElse(site.lang)
      out("errorlang") = "en"
    out

  private def error(failure: ApiFailure, form: AnswerForm): ujson.Obj =
    val usage = s"See ${site.address("api.php")} for API usage. $Announcements"
    if form.errors == ErrorForm.Old then
      val error = ujson.Obj("code" -> failure.code, "info" -> failure.said.plain)
      failure.data.foreach(error.value ++= _.value)
      error(if form.isOld then "*" else "docref") = usage
      ujson.Obj("error" -> error)
    else
      val error = message(failure.code, failure.said, failure.data, failure.module, form)
      ujson.Obj("errors" -> ujson.Arr(error), (if form.isOld then "*" else "docref") -> usage)

  private def warningsOf(warnings: Vector[ApiWarning], form: AnswerForm): ujson.Value =
    if form.errors == ErrorForm.Old then
      val byModule = warnings.map(_.module).distinct.sortBy(_ != Main)
      ujson.Obj.from(
        byModule.map: module =>
          val texts = warnings.filter(_.module == module).map(_.said.plain).distinct
          module -> ujson.Obj((if form.isOld then "*" else "warnings") -> texts.mkString("\n"))
      )
    else ujson.Arr.from(warnings.distinct.map(w => message(w.code, w.said, w.data, w.module, form)))

  private def message(
      code: String,
      said: ApiText,
      data: Option[ujson.Obj],
      module: String,
      form: AnswerForm
  ): ujson.Obj =
    val message = ujson.Obj("code" -> code)
    val main = if form.isOld then "*" else if form.errors == ErrorForm.Html then "html" else "text"
    textOf(said, form.errors).foreach(message(main) = _)
    data.foreach(message("data") = _)
    message("module") = module
    message

  private def textOf(said: ApiText, form: ErrorForm): Option[String] = form match
    case ErrorForm.Html                      => Some(said.html)
    case ErrorForm.Wikitext                  => Some(said.wikitext(protocols))
    case ErrorForm.Plaintext | ErrorForm.Old => Some(said.plain)
    case ErrorForm.CodeOnly                  => None

private[api] object AnswerJson:

  /** Words for the wiki's own language, as nobody has set another. */
  private val OfWiki = Set("user", "content")

  private val Announcements: String = Escaping.html(OldWays.Help.said.plain)

  /** What of an answer is not as MediaWiki has it, by the kinds of the problems, with their first
    * places in the text and nothing of the text itself.
    */
  def notRendered(module: String, problems: Vector[Problem]): Vector[ApiWarning] =
    val kinds = problems.map(_.kind.productPrefix).distinct
    kinds.map: kind =>
      val places = problems.filter(_.kind.productPrefix == kind).map(_.call).distinct
      val shown = places.take(MostPlaces).map(span => s"${span.start}-${span.end}").mkString(", ")
      val rest = if places.sizeIs > MostPlaces then s" and ${places.size - MostPlaces} more" else ""
      ApiWarning(
        module,
        "mediawiki4s-notrendered",
        ApiText("Not as MediaWiki has it: $1 at $2$3.", kind, shown, rest)
      )

  private val MostPlaces = 10

  extension (site: SiteInfo.General)
    /** The whole address of `script`, one of the wiki's own. */
    private def address(script: String): String =
      val server = if site.server.startsWith("//") then s"https:${site.server}" else site.server
      s"$server${site.scriptpath}/$script"
