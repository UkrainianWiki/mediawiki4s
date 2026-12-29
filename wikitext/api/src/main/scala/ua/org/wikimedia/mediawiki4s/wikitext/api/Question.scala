package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.apidocs.{ApiDocs, ModuleDoc}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.modules.generated.{ExpandTemplatesParams, ParseParams}

/** What a request asks. */
private[api] enum Question:
  case Parse(asked: ParseAsked)
  case Expand(asked: ExpandAsked)

/** The text that `action=parse` is to render. */
private[api] enum PageOf:

  /** A page of the wiki; `follows` tells to go where it redirects. */
  case Named(title: String, follows: Boolean)

  case Numbered(page: PageId, follows: Boolean)

  case Revised(revision: RevisionId)

  /** A text of the request itself, as if of the page `title` or of that of `revision`. `isWikitext`
    * when the request says so.
    */
  case Given(
      text: Option[String],
      title: Option[String],
      revision: Option[RevisionId],
      isWikitext: Boolean
  )

/** The part of a page that is asked for. */
private[api] enum SectionOf:

  /** Of the number `index`, `T-1` for one of a template. */
  case Numbered(index: String)

  /** One that the text of the request adds to the page, under a heading. */
  case New(heading: Option[String])

/** A request `action=parse`.
  *
  * @param summary
  *   the summary of an edit that is to be shown too
  * @param isTransformed
  *   whether the text is to be shown as it would be saved (`pst`)
  * @param isOnlyTransformed
  *   whether nothing but that text is asked for (`onlypst`)
  */
final private[api] case class ParseAsked(
    of: PageOf,
    props: Set[ParseParams.Prop],
    section: Option[SectionOf],
    summary: Option[String],
    isTransformed: Boolean,
    isOnlyTransformed: Boolean,
    hasContents: Boolean,
    hasEditLinks: Boolean,
    wrapper: Option[String]
)

/** A request `action=expandtemplates`; `props` is `None` for one that asks in the old way. */
final private[api] case class ExpandAsked(
    text: String,
    title: Option[String],
    revision: Option[RevisionId],
    props: Option[Set[ExpandTemplatesParams.Prop]],
    keepsComments: Boolean
)

/** What stands at the top of every answer when a request asks for it. */
final private[api] case class Extras(
    requestId: Option[String],
    hasTime: Boolean,
    hasLanguages: Boolean,
    language: Option[String],
    errorLanguage: Option[String]
)

/** A request as it was read.
  *
  * @param warnings
  *   what is to be told in any case
  * @param later
  *   what is told only with an answer, after the warnings that come of making it
  */
final private[api] case class Read(
    outcome: Either[ApiFailure, Question],
    form: AnswerForm,
    extras: Extras,
    warnings: Vector[ApiWarning],
    later: Vector[ApiWarning]
)

private[api] object Question:

  private val Rendering = "parse"
  private val Expansion = "expandtemplates"

  /** The actions that are answered. */
  val Actions: Vector[String] = Vector(Rendering, Expansion)

  /** Parameters of the format, of which the recorded ones have no module. */
  private val OfFormat = Set("format", "formatversion", "utf8", "ascii", "callback")

  private val all = ApiDocs()
  private val modules =
    (Main +: Actions).map(path => path -> all.module(path).get).toMap

  /** What is recorded of the module `path`, one of [[Actions]] or `main`. */
  def docs(path: String): ModuleDoc = modules(path)

  /** Whether `code` may be one of a language; one that may not counts as not given
    * (`RequestContext::sanitizeLangCode`).
    */
  private def isLanguage(code: String): Boolean =
    code.nonEmpty && !code.exists(":/\\\u0000&<>'\"%\ufffd".contains(_))

  /** Reads the parameters of a request in the order in which they came. */
  def read(params: Vector[(String, String)]): Read =
    val sent = params.toMap
    val version = sent.getOrElse("formatversion", "1")
    val errors = sent
      .get("errorformat")
      .flatMap(name => ErrorForm.values.find(_.wire == name))
      .getOrElse(ErrorForm.Old)
    val form = AnswerForm(!NewVersions(version), errors)
    val main = SentValues.of(docs(Main), sent - "format" - "action")
    val extras = Extras(
      main.text("requestid"),
      main.flag("curtimestamp"),
      main.flag("responselanginfo"),
      main.text("uselang").filter(isLanguage),
      main.text("errorlang")
    )
    if version != "1" && !NewVersions(version) then noVersion(version, extras)
    else
      val asked = for
        _ <- ofFormat(sent).toLeft(())
        action <- actionOf(sent)
        _ <- main.failure.toLeft(())
        _ <- Unsupported.in(Main, main.all(_).getOrElse(Vector.empty)).toLeft(())
        _ <- notAsserted(main).toLeft(())
      yield SentValues.of(docs(action), sent)
      asked match
        case Left(failure) => Read(Left(failure), form, extras, main.warnings, Vector.empty)
        case Right(values) =>
          val unknown = params.map((name, _) => name).distinct.filterNot(isKnown(values.module))
          val (outcome, soon, later) = questionOf(values)
          Read(
            outcome,
            form,
            extras,
            main.warnings ++ values.warnings ++ soon,
            later ++ Option.when(unknown.nonEmpty)(unrecognized(unknown))
          )

  private val NewVersions = Set("2", "latest")

  private def isKnown(module: ModuleDoc)(name: String): Boolean =
    OfFormat(name) || Vector(docs(Main), module).exists(_.parameter(name).isDefined)

  private def unrecognized(names: Vector[String]): ApiWarning =
    val word = if names.sizeIs > 1 then "parameters" else "parameter"
    ApiWarning(
      Main,
      "unrecognizedparams",
      ApiText(s"Unrecognized $word: $$1.", names.mkString(", "))
    )

  /** MediaWiki writes this error itself in the old form, and says so. */
  private def noVersion(version: String, extras: Extras): Read =
    val said = ApiText(SentValues.NoValue, "formatversion", version)
    Read(
      Left(ApiFailure(Main, "badvalue", said)),
      AnswerForm(isOld = true, ErrorForm.Old),
      extras,
      Vector(
        ApiWarning("json", "badvalue", said),
        ApiWarning(
          Main,
          "errorprinterfailed",
          ApiText("Error printer failed. Will retry without params.")
        )
      ),
      Vector.empty
    )

  private def ofFormat(sent: Map[String, String]): Option[ApiFailure] =
    sent
      .get("format")
      .filter(_ != "json")
      .map(formatFailure)
      .orElse:
        Unsupported.in("json", sent.get(_).toVector)

  private def formatFailure(format: String): ApiFailure =
    if docs(Main)
        .parameter("format")
        .flatMap(_.enumeration)
        .exists(_.values.exists(_.wire == format))
    then Unsupported.failure(Main, "format", Some(format), "answers are JSON")
    else ApiFailure(Main, "badvalue", ApiText(SentValues.NoValue, "format", format))

  private def actionOf(sent: Map[String, String]): Either[ApiFailure, String] =
    val action = sent.getOrElse("action", "help")
    Either.cond(
      Actions.contains(action),
      action, {
        val others = " This server answers <kbd>parse</kbd> and <kbd>expandtemplates</kbd>."
        val isAction = docs(Main)
          .parameter("action")
          .flatMap(_.enumeration)
          .exists(_.values.exists(_.wire == action))
        val template = SentValues.NoValue + (if isAction then others else "")
        ApiFailure(Main, "badvalue", ApiText(template, "action", action))
      }
    )

  /** Nobody is logged in here. */
  private def notAsserted(main: SentValues): Option[ApiFailure] =
    val end = "so the action could not be completed."
    val ofRight = main.text("assert") match
      case Some("user") => Some("assertuserfailed" -> ApiText(s"You are no longer logged in, $end"))
      case Some("bot")  =>
        Some("assertbotfailed" -> ApiText(s"You do not have the \"bot\" right, $end"))
      case _ => None
    ofRight
      .orElse(
        main
          .text("assertuser")
          .map(name =>
            "assertnameduserfailed" ->
              ApiText(s"You are no longer logged in as \"$$1\", $end", name)
          )
      )
      .map((code, said) => ApiFailure(Main, code, said))

  private type Outcome = (Either[ApiFailure, Question], Vector[ApiWarning], Vector[ApiWarning])

  private def questionOf(values: SentValues): Outcome =
    val refused =
      values.failure.orElse(
        Unsupported.in(values.module.path, values.all(_).getOrElse(Vector.empty))
      )
    refused match
      case Some(failure) => (Left(failure), Vector.empty, Vector.empty)
      case None => if values.module.path == Rendering then parse(values) else expand(values)

  private def parse(values: SentValues): Outcome =
    val props =
      ParseParams.Prop.values.filter(p => values.all("prop").exists(_.contains(p.wire))).toSet
    val outcome = for
      _ <- together(values).toLeft(())
      section <- sectionOf(values)
      page <- pageOf(values, section)
      _ <- notWikitext(values, page).toLeft(())
    yield Parse(
      ParseAsked(
        page,
        props,
        section,
        values.text("summary"),
        values.flag("pst"),
        values.flag("onlypst"),
        hasContents = !values.flag("disabletoc"),
        hasEditLinks = !values.flag("disableeditsection"),
        values.text("wrapoutputclass").filter(_.nonEmpty)
      )
    )
    val asksModules = props(ParseParams.Prop.Modules) && !values.flag("onlypst") &&
      !props(ParseParams.Prop.Jsconfigvars) && !props(ParseParams.Prop.Encodedjsconfigvars)
    (
      outcome,
      Vector.empty,
      noText(values, props).toVector ++ Option.when(asksModules)(noVars(Rendering))
    )

  private def expand(values: SentValues): Outcome =
    val names = values.all("prop")
    val props =
      names.map(all => ExpandTemplatesParams.Prop.values.filter(p => all.contains(p.wire)).toSet)
    val asksModules = props.exists(all =>
      all(ExpandTemplatesParams.Prop.Modules) &&
        !all(ExpandTemplatesParams.Prop.Jsconfigvars) &&
        !all(ExpandTemplatesParams.Prop.Encodedjsconfigvars)
    )
    val asked = ExpandAsked(
      values.text("text").getOrElse(""),
      values.text("title"),
      values.number("revid").map(RevisionId(_)),
      props,
      keepsComments = values.flag("includecomments")
    )
    (
      Right(Expand(asked)),
      if props.isEmpty then Vector(OldWays.NoProp, OldWays.Help) else Vector.empty,
      Option.when(asksModules)(noVars(Expansion)).toVector
    )

  private val Pages = Vector("page", "pageid", "oldid")

  /** Of a page, its number, a revision and a text only one may be given. */
  private def together(values: SentValues): Option[ApiFailure] =
    Vector("text", "title", "revid").iterator
      .map: other =>
        // MediaWiki names them in the order of the module's parameters.
        values.module.parameters
          .map(_.wireName)
          .filter(name => (name == other || Pages.contains(name)) && values.flag(name))
      .find(_.sizeIs > 1)
      .map: names =>
        val named = names.map(name => s"<var>$name</var>")
        val list = s"${named.init.mkString(", ")} and ${named.last}"
        ApiFailure(
          Rendering,
          "invalidparammix",
          ApiText(s"The parameters $list can not be used together.")
        )

  private val SectionId = "(?:T-)?[0-9]+".r

  private def sectionOf(values: SentValues): Either[ApiFailure, Option[SectionOf]] =
    values.text("section") match
      case None        => Right(None)
      case Some("new") => Right(Some(SectionOf.New(values.text("sectiontitle"))))
      case Some(id) if SectionId.matches(id) => Right(Some(SectionOf.Numbered(id)))
      case Some(_)                           =>
        val said = "The <var>section</var> parameter must be a valid section ID or <kbd>new</kbd>."
        Left(ApiFailure(Rendering, "invalidsection", ApiText(said)))

  private def pageOf(values: SentValues, section: Option[SectionOf]): Either[ApiFailure, PageOf] =
    val follows = values.flag("redirects")
    val page = values
      .number("oldid")
      .map(id => PageOf.Revised(RevisionId(id)))
      .orElse(values.number("pageid").map(id => PageOf.Numbered(PageId(id), follows)))
      .orElse(values.text("page").map(PageOf.Named(_, follows)))
    (page, section) match
      case (Some(_), Some(SectionOf.New(_))) =>
        val said = "<kbd>section=new</kbd> cannot be combined with the <var>oldid</var>, " +
          "<var>pageid</var> or <var>page</var> parameters. Please use <var>title</var> and " +
          "<var>text</var>."
        Left(ApiFailure(Rendering, "invalidparammix", ApiText(said)))
      case (Some(page), _) => Right(page)
      case (None, _)       =>
        val revision = values.number("revid").map(RevisionId(_))
        Right(
          PageOf.Given(
            values.text("text"),
            values.text("title"),
            revision,
            values.flag("contentmodel")
          )
        )

  private val Wikitext = ContentModels.Wikitext

  private def notWikitext(values: SentValues, page: PageOf): Option[ApiFailure] = page match
    case PageOf.Given(_, _, _, _) =>
      val model = values.text("contentmodel").filter(_ != Wikitext)
      val format = values.text("contentformat").filter(_ != "text/x-wiki")
      model
        .map(name =>
          Unsupported.failure(Rendering, "contentmodel", Some(name), Unsupported.OnlyWikitext)
        )
        .orElse(
          format.map(name =>
            ApiFailure(
              Rendering,
              "badformat-generic",
              ApiText(
                "The requested format $1 is not supported for content model $2.",
                name,
                Wikitext
              )
            )
          )
        )
    case _ => None

  private def noText(values: SentValues, props: Set[ParseParams.Prop]): Option[ApiWarning] =
    val has = values.flag
    if Pages.exists(has) then None
    else if has("text") then
      Option.unless(has("title") || has("revid") || has("contentmodel")):
        ApiWarning(
          Rendering,
          "parse-nocontentmodel",
          ApiText(
            "No <var>title</var> or <var>contentmodel</var> was given, assuming $1.",
            Wikitext
          )
        )
    else if props.isEmpty then None
    else if has("revid") then Some(withoutText("revid", "oldid"))
    else if has("title") then Some(withoutText("title", "page"))
    else None

  private def withoutText(used: String, meant: String): ApiWarning =
    ApiWarning(
      Rendering,
      s"parse-${used}withouttext",
      ApiText(
        s"<var>$used</var> used without <var>text</var>, and parsed page properties were " +
          s"requested. Did you mean to use <var>$meant</var> instead of <var>$used</var>?"
      )
    )

  private def noVars(module: String): ApiWarning =
    ApiWarning(
      module,
      "moduleswithoutvars",
      ApiText(
        "Property <kbd>modules</kbd> was set but not <kbd>jsconfigvars</kbd> or " +
          "<kbd>encodedjsconfigvars</kbd>. Configuration variables are necessary for proper " +
          "module usage."
      )
    )

/** The module of the parameters that every request may have. */
private[api] val Main = "main"
