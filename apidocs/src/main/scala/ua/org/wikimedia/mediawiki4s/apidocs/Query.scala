package ua.org.wikimedia.mediawiki4s.apidocs

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*
import scala.util.Try

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.Pipeline

/** The query strings of the API's help (`action=query&list=categorymembers&cmtitle=…`), read as the
  * parameters of a request.
  */
object Query:

  private val PairSeparator = "&"
  private val NameEnd = '='
  private val Escape = '%'
  private val EncodedSpace = '+'
  private val Space = ' '
  private val EscapeLength = 3
  private val HexRadix = 16

  /** The first code point past ASCII. */
  private val AsciiEnd = 128

  /** The wire values a boolean parameter takes as on, which become `ParamValue.Flag`. */
  private val FlagValues = Set("", "1")

  /** A query string as parameters, in its order: names and values percent-decoded (as UTF-8, a
    * malformed sequence kept as it is, an invalid byte read as U+FFFD) and `+` read as a space; a
    * piece without `=` has the value `""`, and an empty piece is skipped.
    *
    * A value is split on `|` (or, when it starts with U+001F, on U+001F) only for a parameter the
    * docs know as multi-valued, and `""` or `"1"` of a boolean parameter is `ParamValue.Flag`;
    * every other value, and every value of a parameter the docs do not know, is
    * `ParamValue.Single`. Which module a name belongs to follows the query's own `action` and the
    * modules it selects, as `Snippet` assigns them; a query without `action` knows no parameter.
    */
  def parse(query: String, docs: ApiDocs): Vector[(String, ParamValue)] =
    val pairs = query
      .split(Pattern.quote(PairSeparator), -1)
      .toVector
      .filter(_.nonEmpty)
      .map { piece =>
        piece.indexOf(NameEnd) match
          case -1 => decode(piece) -> ""
          case at => decode(piece.substring(0, at)) -> decode(piece.substring(at + 1))
      }
    val action = pairs.collectFirst { case (Layout.ActionName, value) => value }
    val layout = Layout(action, pairs, docs)
    pairs.map { (name, value) =>
      name -> layout
        .lookup(name)
        .fold[ParamValue](ParamValue.Single(value))(found => read(found.doc, value))
    }

  /** A query string as a request: its first `action` (a value that is not empty) as the request's
    * action, and its other parameters as `parse` reads them, without any `action`; `None` for a
    * query without an action. The request is a plain `ApiRequest`, neither posted nor a write and
    * without a token type: the snippet of it (`Snippet.render`) builds it as the action's class
    * does.
    */
  def request(query: String, docs: ApiDocs): Option[ApiRequest] =
    val params = parse(query, docs)
    params
      .collectFirst { case (Layout.ActionName, ParamValue.Single(action)) => action }
      .filter(_.nonEmpty)
      .map(action => ApiRequest(action, params.filterNot((name, _) => name == Layout.ActionName)))

  private def read(doc: ParamDoc, value: String): ParamValue =
    if doc.kind == ParamKind.Bool && FlagValues(value) then ParamValue.Flag
    else if doc.multi then ParamValue.Multi(Wire.split(value))
    else ParamValue.Single(value)

  /** Percent-decoding of a query string's piece. */
  private[apidocs] def decode(text: String): String =
    val out = ByteArrayOutputStream()
    @tailrec def loop(at: Int): Unit =
      if at < text.length then
        text.charAt(at) match
          case EncodedSpace =>
            out.write(Space.toInt)
            loop(at + 1)
          case Escape if escapeAt(text, at) =>
            out.write(Integer.parseInt(text.substring(at + 1, at + EscapeLength), HexRadix))
            loop(at + EscapeLength)
          case _ =>
            val end = Vector(text.indexOf(Escape, at + 1), text.indexOf(EncodedSpace, at + 1))
              .filter(_ >= 0)
              .minOption
              .getOrElse(text.length)
            out.writeBytes(text.substring(at, end).getBytes(StandardCharsets.UTF_8))
            loop(end)
    loop(0)
    String(out.toByteArray, StandardCharsets.UTF_8)

  /** Whether two ASCII hex digits follow the `%` at `at` (as PHP's `urldecode` reads them). */
  private def escapeAt(text: String, at: Int): Boolean =
    at + EscapeLength <= text.length &&
      text
        .substring(at + 1, at + EscapeLength)
        .forall(c => c < AsciiEnd && Character.digit(c, HexRadix) >= 0)

/** The wire form of a parameter's value, as the pipeline sends it and as MediaWiki splits it. The
  * artifacts of one version share it (the command line reads values with it).
  */
private[mediawiki4s] object Wire:

  val Separator: Char = '\u001f'
  private val Pipe = "|"

  /** The value as the pipeline encodes it; `None` for a multi-value it refuses (one with U+001F).
    */
  def of(value: ParamValue): Option[String] = Try(Pipeline.encodeValue(value)).toOption

  /** The values of a multi-valued parameter, as MediaWiki reads them: none for `""` or a lone
    * U+001F, the pieces between U+001F for a value that starts with it, else the pieces between
    * `|`.
    */
  def split(wire: String): Vector[String] =
    if wire.isEmpty || wire == Separator.toString then Vector.empty
    else if wire.charAt(0) == Separator then
      wire.substring(1).split(Pattern.quote(Separator.toString), -1).toVector
    else wire.split(Pattern.quote(Pipe), -1).toVector

/** A parameter found in a module: its doc and, for a templated one, the values of its variables in
  * the order of `templateVars`.
  *
  * @param doc
  *   the parameter as the docs record it
  * @param variables
  *   the values the wire name gives the template's variables (`main` for `slot` in
  *   `rvcontentformat-main`); empty for a parameter that is not templated
  */
final case class Found(doc: ParamDoc, variables: Vector[String])

/** A module whose class takes some of a request's parameters.
  *
  * @param module
  *   the module's docs
  * @param prefix
  *   what the request puts before the module's own wire names: the generator's `g`, else `""`
  * @param selectedBy
  *   the action's parameter that selects the module (`list`, `generator`), `None` for the action
  *   and for the main module
  */
final case class Owner(
    module: ModuleDoc,
    prefix: String,
    selectedBy: Option[String]
):

  /** The hash of the module's set and path, `prefix` and `selectedBy`: equal owners have equal
    * ones, and a layout's grouping by owner does not hash the module's whole docs (its parameters
    * and help) each time.
    */
  override def hashCode: Int = (module.set, module.path, prefix, selectedBy).hashCode

  /** Whether the module is selected as the generator (its names carry `prefix`). */
  def generator: Boolean = prefix.nonEmpty

  /** The wire name as the module's class knows it: the name without `prefix`. */
  def local(wire: String): String = wire.stripPrefix(prefix)

  /** The module's parameter of this wire name: an exact name first, then a templated one. */
  def lookup(wire: String): Option[Found] =
    if !wire.startsWith(prefix) then None
    else
      val name = local(wire)
      module
        .parameter(name)
        .filter(_.templateVars.isEmpty)
        .map(Found(_, Vector.empty))
        .orElse(module.parameters.iterator.flatMap(Template.matching(_, name)).nextOption())

  /** The wire names of the module's parameters that are not templated, as this request sends them
    * (`prefix` before each), in the module's order.
    */
  def wireNames: Vector[String] =
    module.parameters.filter(_.templateVars.isEmpty).map(prefix + _.wireName)

  /** The module's templated parameters (`rvcontentformat-{slot}`), in the module's order. */
  def templates: Vector[ParamDoc] = module.parameters.filter(_.templateVars.nonEmpty)

  /** Whether a name the module does not know starts with the module's own prefix. */
  private[apidocs] def claims(wire: String): Boolean =
    module.prefix.nonEmpty && wire.startsWith(prefix + module.prefix)

  private[apidocs] def claimLength: Int = prefix.length + module.prefix.length

/** The names of a templated parameter (`rvcontentformat-{slot}`). */
object Template:

  private val Variable = Pattern.compile("\\{([^{}]+)\\}")
  private val AnyValue = "(.+?)"

  /** The parameter, with its variables' values, when the wire name is one of its names; `None` for
    * a parameter that is not templated. A token of the name that is not a declared variable is
    * text, and a variable that appears twice must take the same value at each place.
    */
  def matching(doc: ParamDoc, wire: String): Option[Found] =
    if doc.templateVars.isEmpty then None
    else
      val tokens = Variable.matcher(doc.wireName).results().iterator().asScala.toVector
      val variables = tokens.filter(t => doc.templateVars.contains(t.group(1)))
      if variables.isEmpty then None
      else
        val starts = 0 +: variables.map(_.end())
        val ends = variables.map(_.start()) :+ doc.wireName.length
        val literals =
          starts.zip(ends).map((from, to) => Pattern.quote(doc.wireName.substring(from, to)))
        val regex =
          literals.head + literals.tail.map(AnyValue + _).mkString
        val matcher = Pattern.compile(regex).matcher(wire)
        if !matcher.matches() then None
        else
          val bound = variables.indices.map(i => variables(i).group(1) -> matcher.group(i + 1))
          val values = bound.groupMap((name, _) => name)((_, value) => value)
          Option.when(values.values.forall(_.distinct.size == 1)) {
            val one = values.map((name, all) => name -> all.head)
            Found(doc, doc.templateVars.flatMap(one.get))
          }

/** Which module takes each parameter of a request: the action, the modules its parameters select
  * (`list`, `prop`, `meta`; the generator, whose names carry its `submoduleParamPrefix`) and the
  * main module (`MainParams`: `uselang`, `maxlag`, …).
  *
  * A name goes to the first of the action, the selected modules in the order they are selected and
  * the main module that has the parameter; a name none of them has goes to the selected module
  * whose prefix it starts with (the longest), else to the action.
  *
  * @param action
  *   the action's module; `None` when the docs do not know the action
  * @param selected
  *   the modules the request's parameters select, in the order they are selected, each once
  * @param main
  *   the main module, unless the docs lack it or it is the action
  */
final class Layout private (
    val action: Option[Owner],
    val selected: Vector[Owner],
    val main: Option[Owner]
):

  private val all: Vector[Owner] = action.toVector ++ selected ++ main.toVector

  /** Every owner: the action, the selected modules and the main module, in that order. */
  def owners: Vector[Owner] = all

  /** The owner of a wire name; `None` for `action` and when the docs do not know the action. */
  def ownerOf(wire: String): Option[Owner] =
    if wire == Layout.ActionName then None
    else
      action.flatMap { actionOwner =>
        all
          .find(_.lookup(wire).isDefined)
          .orElse(selected.filter(_.claims(wire)).maxByOption(_.claimLength))
          .orElse(Some(actionOwner))
      }

  /** The parameter of a wire name in its owner. */
  def lookup(wire: String): Option[Found] = ownerOf(wire).flatMap(_.lookup(wire))

/** Builds the layout of a request. */
object Layout:

  /** The parameter that names the action; it belongs to no owner. */
  val ActionName: String = "action"
  private val ActionGroup = "action"

  /** The path of the main module. */
  val MainPath: String = "main"
  private val PathSeparator = "+"

  /** The module whose submodules a generator selects, whatever the action. */
  private val GeneratorParent = "query"

  /** The layout of a request of this action, from its parameters in wire form (`name` and the value
    * as sent): a parameter of the action that selects submodules selects each module its value
    * names (a multi-valued one split as MediaWiki splits it); a value the docs do not know selects
    * nothing. An action the docs do not know, or a module that is not an action, gives a layout
    * without owners.
    */
  def apply(action: Option[String], wires: Vector[(String, String)], docs: ApiDocs): Layout =
    action.flatMap(docs.module).filter(_.group == ActionGroup) match
      case None            => new Layout(None, Vector.empty, None)
      case Some(actionDoc) =>
        val selected = for
          (name, wire) <- wires
          param <- actionDoc.parameter(name).toVector if param.submodules
          value <- if param.multi then Wire.split(wire) else Vector(wire)
          owner <- submodule(actionDoc, param, value, docs).toVector
        yield owner
        val main = docs.module(MainPath).filter(_.path != actionDoc.path).map(Owner(_, "", None))
        new Layout(Some(Owner(actionDoc, "", None)), selected.distinct, main)

  private def submodule(
      action: ModuleDoc,
      param: ParamDoc,
      value: String,
      docs: ApiDocs
  ): Option[Owner] = param.submoduleParamPrefix match
    case Some(prefix) =>
      docs
        .module(GeneratorParent + PathSeparator + value)
        .filter(_.generator)
        .map(Owner(_, prefix, Some(param.wireName)))
    case None =>
      docs.module(action.path + PathSeparator + value).map(Owner(_, "", Some(param.wireName)))
