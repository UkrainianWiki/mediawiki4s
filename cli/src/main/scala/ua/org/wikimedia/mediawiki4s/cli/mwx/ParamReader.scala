package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.file.Path
import java.util.Locale

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.FilePart
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.apidocs.Found
import ua.org.wikimedia.mediawiki4s.apidocs.Layout
import ua.org.wikimedia.mediawiki4s.apidocs.ParamDoc
import ua.org.wikimedia.mediawiki4s.apidocs.ParamKind
import ua.org.wikimedia.mediawiki4s.apidocs.Wire
import ua.org.wikimedia.mediawiki4s.cli.Suggest
import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** A request's parameters as read from the command line's words.
  *
  * @param params
  *   the parameters in the order of their first word, then the secrets read from the environment
  * @param files
  *   the file parts of the upload parameters given as `@{path}`
  * @param unknown
  *   what the docs do not know, sent as it is (only when unknown names are allowed): a selecting
  *   word's value as `{name}={value}`, then each parameter's name
  * @param secrets
  *   the names whose value is secret (read from the environment), which `toString` redacts beside
  *   every name `ApiRequest.isSecret` holds
  */
private[mediawiki4s] final case class Built(
    params: Vector[(String, ParamValue)],
    files: Vector[FilePart],
    unknown: Vector[String],
    secrets: Set[String]
):

  /** The fields, with the value of a secret shown as `<redacted>` and the files without their
    * bytes. The text does not start with `Built(`, so ScalaTest's prettifier, which prints a case
    * class's raw fields when its text starts so, prints this text instead.
    */
  override def toString: String =
    s"Built{${Redact.params(params, secrets)},$files,$unknown,$secrets}"

/** Reads `name=value` words into a request's parameters, by the recorded docs of the action and of
  * the modules the words select.
  */
private[mediawiki4s] object ParamReader:

  /** The parameter the session fills; never taken from the command line. */
  private[mwx] val TokenName = "token"

  /** Marks a value as the path of a file, for an upload parameter; doubled, a literal `@`. */
  private val FileMark = "@"
  private val FileContentType = "application/octet-stream"

  /** The values of a boolean parameter that set it, as `ParamValue.Flag`. */
  private val FlagValues = Set("", "1")

  /** The parameters the library sets (the pipeline's on every request, the session's assertion
    * while credentials are set) and the tool's option for each, if any: refused as words, with the
    * session's [[TokenName]] the parameters a replay leaves out (`Replay.Dropped`).
    */
  private[mwx] val SetByTool = Map(
    "format" -> Some("-o"),
    "formatversion" -> None,
    "errorformat" -> None,
    "assert" -> None,
    "assertuser" -> None
  )

  /** The prefix of the environment variable that holds a secret parameter's value. */
  private val SecretPrefix = "MWX_"

  /** What a word gives: a parameter's value, or a file part. */
  private enum Piece:
    case Value(name: String, value: ParamValue, multi: Boolean, unknown: Boolean)
    case File(part: FilePart)

  /** Whether a parameter's value is secret: its name may hold one (a token, a password) or the docs
    * mark it sensitive.
    */
  def secret(name: String, doc: Option[ParamDoc]): Boolean =
    ApiRequest.isSecret(name) || doc.exists(_.sensitive)

  /** The parameters of a request of `action` from its words.
    *
    * The words whose name is a parameter of the action that selects submodules (`list`, `prop`,
    * `generator`) decide which modules' parameters the others may name; a value of theirs the docs
    * do not know is refused with the nearest values, unless `allowUnknown`. Then each word is read
    * by the parameter it names: a bare name sets a boolean; a multi-valued parameter takes its
    * values from `a|b` (or U+001F) and from repeated words; an upload parameter given `@{path}`
    * reads the file with `readFile` (`@@x` is the literal `@x`). A secret's value is never taken
    * from a word: it comes from the variable `MWX_{NAME}` of `env`. A name the docs do not know is
    * refused with the nearest names, unless `allowUnknown`, when it is sent as it is and listed in
    * `Built.unknown`. A word without a name, `action`, `token` and the parameters the pipeline sets
    * (`format`, `formatversion`, `errorformat`) are refused. No message holds a value given for a
    * secret.
    */
  def read(
      action: String,
      words: Vector[Word],
      facts: Facts,
      env: Map[String, String],
      readFile: Path => Array[Byte],
      allowUnknown: Boolean
  ): Either[UsageError, Built] =
    for
      (layout, unknownValues) <- selectionOf(action, words, facts, allowUnknown)
      built <- words.foldLeft[Either[UsageError, Built]](
        Right(Built(Vector.empty, Vector.empty, unknownValues, Set.empty))
      ) { (sofar, word) =>
        for
          built <- sofar
          piece <- pieceOf(word, layout, readFile, allowUnknown)
          next <- add(built, piece)
        yield next
      }
    yield
      val fromEnv = secretsFromEnv(built, layout, env)
      built.copy(
        params = built.params ++ fromEnv,
        secrets = fromEnv.map((name, _) => name).toSet
      )

  /** The layout of a request of `action` from its words, by the same first phase as [[read]]: the
    * action, the modules its selecting words name and the main module; a selecting word's value the
    * docs do not know is refused with the nearest values, unless `allowUnknown`.
    */
  private[mwx] def layout(
      action: String,
      words: Vector[Word],
      facts: Facts,
      allowUnknown: Boolean
  ): Either[UsageError, Layout] =
    selectionOf(action, words, facts, allowUnknown).map((layout, _) => layout)

  /** The layout of the request (the action and the modules its selecting words name) and, with
    * `allowUnknown`, the selecting words' values the docs do not know as `{name}={value}`.
    */
  private def selectionOf(
      action: String,
      words: Vector[Word],
      facts: Facts,
      allowUnknown: Boolean
  ): Either[UsageError, (Layout, Vector[String])] =
    val selectors = for
      actionDoc <- facts.action(action).toVector
      case Word.Param(name, Some(value)) <- words
      param <- actionDoc.parameter(name).toVector if param.submodules
    yield param -> value
    val unknownValues = selectors.flatMap((param, value) => unknownOf(param, value))
    val layout =
      Layout(Some(action), selectors.map((param, value) => param.wireName -> value), facts.docs)
    unknownValues.headOption match
      case Some((param, value)) if !allowUnknown =>
        val known = param.enumeration.toVector.flatMap(_.values.map(_.wire))
        Left(
          UsageError(s"unknown value $value of ${param.wireName}", Suggest.nearest(value, known))
        )
      case _ =>
        Right(layout -> unknownValues.map((param, value) => s"${param.wireName}=$value"))

  /** The values of a selecting word that the docs do not know. */
  private def unknownOf(param: ParamDoc, value: String): Vector[(ParamDoc, String)] =
    param.enumeration.toVector.flatMap { enumeration =>
      val accepted = (enumeration.values.map(_.wire) ++ enumeration.internalValues).toSet
      val values = if param.multi then Wire.split(value) else Vector(value)
      values.filterNot(accepted).map(param -> _)
    }

  private def pieceOf(
      word: Word,
      layout: Layout,
      readFile: Path => Array[Byte],
      allowUnknown: Boolean
  ): Either[UsageError, Piece] = word match
    case Word.Param("", _) =>
      Left(UsageError("a parameter word needs a name before its ="))
    case Word.Param(name, _) if SetByTool.contains(name) =>
      val option = SetByTool.get(name).flatten.fold("")(o => s": use $o for the output")
      Left(UsageError(s"$name is set by mwx$option"))
    case Word.Param(Layout.ActionName, value) =>
      Left(UsageError(s"the action is the command: mwx ${value.getOrElse("{action}")}"))
    case Word.Param(TokenName, _) =>
      Left(UsageError(s"$TokenName is filled by the session"))
    case Word.Param(name, value) =>
      val found = layout.lookup(name)
      if secret(name, found.map(_.doc)) then
        Left(UsageError(s"$name is secret: set ${variable(name)} instead"))
      else
        found match
          case Some(Found(doc, _))  => known(name, value, doc, readFile)
          case None if allowUnknown =>
            Right(
              Piece.Value(
                name,
                value.fold(ParamValue.Flag)(ParamValue.Single(_)),
                multi = false,
                unknown = true
              )
            )
          case None =>
            Left(
              UsageError(
                s"unknown parameter $name",
                Suggest.nearest(name, layout.owners.flatMap(_.wireNames))
              )
            )

  /** A word of a parameter the docs know. */
  private def known(
      name: String,
      value: Option[String],
      doc: ParamDoc,
      readFile: Path => Array[Byte]
  ): Either[UsageError, Piece] =
    def one(v: ParamValue) = Right(Piece.Value(name, v, multi = false, unknown = false))
    def single(v: String) = one(ParamValue.Single(v))
    (doc.kind, value) match
      case (ParamKind.Bool, None)                     => one(ParamValue.Flag)
      case (ParamKind.Bool, Some(v)) if FlagValues(v) => one(ParamValue.Flag)
      case (ParamKind.Bool, Some(_))                  =>
        Left(UsageError(s"$name is a flag: give it bare, or leave it out"))
      case (_, None) =>
        Left(UsageError(s"parameter $name needs a value"))
      case (ParamKind.Upload, Some(v)) if v.startsWith(FileMark + FileMark) =>
        single(v.stripPrefix(FileMark))
      case (ParamKind.Upload, Some(v)) if v.startsWith(FileMark) =>
        file(name, v.stripPrefix(FileMark), readFile)
      case (_, Some(v)) if doc.multi =>
        Right(Piece.Value(name, ParamValue.Multi(Wire.split(v)), multi = true, unknown = false))
      case (_, Some(v)) =>
        single(v)

  private def file(
      name: String,
      path: String,
      readFile: Path => Array[Byte]
  ): Either[UsageError, Piece] =
    val part = for
      at <- Try(Path.of(path))
      bytes <- Try(readFile(at))
    yield FilePart(name, Option(at.getFileName).fold(path)(_.toString), FileContentType, bytes)
    part.toEither.left
      .map(e =>
        UsageError(s"cannot read $path for $name: ${Option(e.getMessage).getOrElse(e.toString)}")
      )
      .map(Piece.File(_))

  /** The built parameters with a piece added: a multi-valued parameter's values joined to those
    * given before, any other parameter refused when it was given before.
    */
  private def add(built: Built, piece: Piece): Either[UsageError, Built] =
    def givenTwice(name: String) = Left(UsageError(s"$name given twice"))
    def asFile(name: String) = built.files.exists(_.name == name)
    piece match
      case Piece.File(part) =>
        if asFile(part.name) || built.params.exists((n, _) => n == part.name) then
          givenTwice(part.name)
        else Right(built.copy(files = built.files :+ part))
      case Piece.Value(name, value, multi, unknown) =>
        built.params.indexWhere((n, _) => n == name) match
          case -1 if asFile(name) => givenTwice(name)
          case -1                 =>
            Right(
              built.copy(
                params = built.params :+ (name -> value),
                unknown = if unknown then built.unknown :+ name else built.unknown
              )
            )
          case at =>
            (built.params(at), value) match
              case ((_, ParamValue.Multi(before)), ParamValue.Multi(more)) if multi =>
                Right(
                  built.copy(params =
                    built.params.updated(at, name -> ParamValue.Multi(before ++ more))
                  )
                )
              case _ => givenTwice(name)

  /** The secret parameters of the request's modules that no word gave and whose variable is set. */
  private def secretsFromEnv(
      built: Built,
      layout: Layout,
      env: Map[String, String]
  ): Vector[(String, ParamValue)] =
    for
      name <- layout.owners.flatMap(_.wireNames).distinct
      if name != TokenName && !built.params.exists((sent, _) => sent == name)
      if secret(name, layout.lookup(name).map(_.doc))
      value <- env.get(variable(name)).toVector if value.nonEmpty
    yield name -> ParamValue.Single(value)

  /** The environment variable of a secret parameter: `MWX_` and its name in upper case. */
  private[mwx] def variable(name: String): String = SecretPrefix + name.toUpperCase(Locale.ROOT)
