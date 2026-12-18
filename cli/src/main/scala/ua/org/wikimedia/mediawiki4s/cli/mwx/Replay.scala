package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

import cats.syntax.all.*
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.apidocs.Layout
import ua.org.wikimedia.mediawiki4s.apidocs.Query
import ua.org.wikimedia.mediawiki4s.apidocs.Wire
import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** A request read from a query string.
  *
  * @param params
  *   the parameters in the query's order, without the dropped ones and `maxlag`, a secret's value
  *   read from the environment
  * @param dropped
  *   the names of the parameters the library sets itself, left out, in the query's order, each once
  * @param maxLag
  *   the query's `maxlag`, which configures the wiki instead of going out as a parameter
  * @param secrets
  *   the names whose value was read from the environment, which `toString` redacts beside every
  *   name `ApiRequest.isSecret` holds
  */
private[mediawiki4s] final case class Replayed(
    action: String,
    params: Vector[(String, ParamValue)],
    dropped: Vector[String],
    maxLag: Option[Int],
    secrets: Set[String]
):

  /** The fields, with the value of a secret shown as `<redacted>`. The text does not start with
    * `Replayed(`, so ScalaTest's prettifier prints this text and not the raw fields.
    */
  override def toString: String =
    s"Replayed{$action,${Redact.params(params, secrets)},$dropped,$maxLag,$secrets}"

/** The query string of a text, from `start` to `end` ([[Replay.querySpan]]). */
private[mwx] final case class QuerySpan(start: Int, end: Int)

/** Replays a request from its query string (`action=edit&title=…`, as a log or a trace shows it).
  */
private[mediawiki4s] object Replay:

  /** The parameters the library sets, which a replay leaves out: those a word may not name
    * (`ParamReader.SetByTool`) and the token the session fills.
    */
  val Dropped: Set[String] = ParamReader.SetByTool.keySet + ParamReader.TokenName

  /** The parameter that configures the wiki's `maxLag` instead of going out. */
  val MaxLagName: String = "maxlag"

  private val WebSchemes = Vector("http://", "https://")
  private val QueryStart = '?'

  /** What starts an address's fragment. */
  private[mwx] val FragmentStart: Char = '#'

  /** The values a log shows for a secret, which the environment's value replaces. */
  private val Placeholders = Set("", ApiRequest.Redacted)

  /** The request of `query` (a query string, or an address with one after `?`; a fragment left
    * out), read as `Query.parse` reads the help's examples: its first non-empty `action` (refused
    * without one), its parameters, typed by that action, without any `action`, without those the
    * library sets itself (listed in `dropped`) and without `maxlag` (in `maxLag`, a whole number).
    * A secret (by name, or marked sensitive in the docs) whose value is `""` or `<redacted>` takes
    * the value of `MWX_{NAME}` (refused when unset); any other value of a secret is refused, the
    * message naming the parameter and never its value.
    */
  def read(query: String, facts: Facts, env: Map[String, String]): Either[UsageError, Replayed] =
    val text = queryOf(query)
    val action = Query.parse(text, facts.docs).collectFirst {
      case (Layout.ActionName, ParamValue.Single(name)) if name.nonEmpty => name
    }
    action.toRight(UsageError("the query string has no action")).flatMap { name =>
      // `Query.parse` types the fields by the query's first `action`, empty or not: led by the
      // action chosen, the query is typed by the action the request is sent as.
      val led = s"${Layout.ActionName}=${URLEncoder.encode(name, StandardCharsets.UTF_8)}&$text"
      val rest = Query.parse(led, facts.docs).filterNot((param, _) => param == Layout.ActionName)
      val dropped = rest.map((param, _) => param).filter(Dropped).distinct
      val kept = rest.filterNot((param, _) => Dropped(param))
      val layout = Layout(Some(name), kept.map((param, value) => param -> wire(value)), facts.docs)
      for
        maxLag <- maxLagOf(kept)
        read <- kept
          .filterNot((param, _) => param == MaxLagName)
          .traverse((param, value) => secretOf(param, value, layout, env))
      yield Replayed(
        name,
        read.map((param, value, _) => param -> value),
        dropped,
        maxLag,
        read.collect { case (param, _, true) => param }.toSet
      )
    }

  /** Where the query string of a text copied from an address lies, as a browser would send it: the
    * text without the blanks around it, up to its first `#` (the fragment, which is never sent;
    * `%23` stays data), then what follows the first `?` of an `http` or `https` address, its scheme
    * in any case (nothing when it has none), or that text without a leading `?`. What follows `end`
    * is the fragment with its `#`, or the trailing blanks.
    */
  private[mwx] def querySpan(text: String): QuerySpan =
    val lead = text.indexWhere(!Character.isWhitespace(_)) match
      case -1 => text.length
      case at => at
    val end = text.indexOf(FragmentStart, lead) match
      case -1 => math.max(lead, text.lastIndexWhere(!Character.isWhitespace(_)) + 1)
      case at => at
    val start =
      if WebSchemes.exists(scheme => text.regionMatches(true, lead, scheme, 0, scheme.length)) then
        text.indexOf(QueryStart, lead) match
          case at if at >= 0 && at < end => at + 1
          case _                         => end
      else if lead < end && text.charAt(lead) == QueryStart then lead + 1
      else lead
    QuerySpan(start, end)

  /** The query string of a text copied from an address ([[querySpan]]). */
  private def queryOf(text: String): String =
    val span = querySpan(text)
    text.substring(span.start, span.end)

  /** The value as the pipeline sends it. */
  private[mwx] def wire(value: ParamValue): String = value match
    case ParamValue.Multi(values) => Wire.of(value).getOrElse(values.mkString("|"))
    case other                    => Wire.of(other).getOrElse("")

  private def maxLagOf(params: Vector[(String, ParamValue)]): Either[UsageError, Option[Int]] =
    params.collectFirst { case (MaxLagName, value) => wire(value) } match
      case None       => Right(None)
      case Some(text) =>
        text.toIntOption
          .map(Some(_))
          .toRight(UsageError(s"$MaxLagName takes a whole number of seconds"))

  /** The parameter as replayed, and whether its value came from the environment. */
  private def secretOf(
      name: String,
      value: ParamValue,
      layout: Layout,
      env: Map[String, String]
  ): Either[UsageError, (String, ParamValue, Boolean)] =
    if !ParamReader.secret(name, layout.lookup(name).map(_.doc)) then Right((name, value, false))
    else
      val variable = ParamReader.variable(name)
      if !Placeholders(wire(value)) then
        Left(UsageError(s"$name is secret: set $variable and write $name=${ApiRequest.Redacted}"))
      else
        env
          .get(variable)
          .filter(_.nonEmpty)
          .map(secret => (name, ParamValue.Single(secret), true))
          .toRight(UsageError(s"$name is secret: set $variable to its value"))
