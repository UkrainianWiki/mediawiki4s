package ua.org.wikimedia.mediawiki4s.apidocs

import java.time.Instant
import java.util.Locale
import java.util.regex.Pattern

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.modules.ParamsSupport
import ua.org.wikimedia.mediawiki4s.modules.generated.QueryParams

/** How a snippet is written.
  *
  * @param comments
  *   each call on a line of its own, followed by `// ` and the first sentence of its help
  * @param redactSecrets
  *   the value of a secret parameter (a name `ApiRequest` redacts, such as `lgpassword` or `token`,
  *   or one the docs mark sensitive) written as the literal `"<redacted>"`, in the same setter or
  *   `param` form; `SnippetOptions(comments)` sets it, and only code that must keep the values
  *   (placeholders of MediaWiki's examples) clears it
  */
final case class SnippetOptions(comments: Boolean, redactSecrets: Boolean)

object SnippetOptions:

  /** Options that redact secrets. */
  def apply(comments: Boolean): SnippetOptions = SnippetOptions(comments, redactSecrets = true)

  /** What `Snippet.render` without options uses: no comments, secrets redacted. */
  val Default: SnippetOptions = SnippetOptions(comments = false)

/** A request as Scala source over the generated classes (`{Module}Params`), for the help of a
  * module or an example of it.
  *
  * The snippet is one expression of type `ApiRequest`, after a header of comment lines
  * `// import {name}`, one per import it needs beyond `Prelude`:
  *   - one module, the action alone: `{Class}({arguments}).{setter}(…)….toRequest`;
  *   - with modules the action selects (`list`, `prop`, `meta`, `generator`) or parameters of the
  *     main module (`uselang`, `maxlag`, …):
  *     `{Class}.meta.request({Class}(…)….toParams ++ {Module}(…)….toParams ++ …)`, the action
  *     first, then the selected modules in the order they are selected, then `MainParams`; a module
  *     appears only with parameters of its own, the generator always. The generator writes
  *     `.toGeneratorParams`, which carries `generator={name}`, so the action's `generator` is left
  *     out. The action's metadata builds the request as `toRequest` does, so it is posted, a write
  *     or given its token type just the same.
  *
  * Which module takes a parameter, and how a value is written, follow `Query`'s rules: a value of
  * its kind becomes the setter's argument (a string literal; `7L`; `0`; `20`; `limitMax()`;
  * `namespaceAll()`; `Instant.parse("…")`; a flag's `x()`; `{Class}.{Enum}.{Case}`, or a literal
  * for an open enumeration's other value; a templated setter's variables first). Any other value
  * (outside a closed enumeration, an internal value, a value that is not of its kind or that the
  * setter would not send as it is), and a parameter the module does not know (also a dynamic one),
  * is set with `.param("{wire}", ParamValue.…)`. A module that cannot be built with its class (a
  * required argument missing or not of its kind) is written as its parameters,
  * `Vector("{wire}" -> ParamValue.…, …)`, the action alone as `{Class}.meta.request(Vector(…))`; an
  * action the docs do not know as `ApiRequest("{action}", "{wire}" -> ParamValue.…, …)`, which has
  * none of the flags of `toRequest`. A parameter named `action` is left out (the action is the
  * request's), as are the request's file parts.
  *
  * With `SnippetOptions.redactSecrets` (the default), a secret parameter's value is written as
  * `"<redacted>"`, so a request that carries a password or a token can be shown; such a snippet
  * still compiles but no longer sends the secret.
  *
  * Names are written as the docs resource gives them, a Scala hard keyword in backticks (`` `type`
  * ``, `` `export` ``); arguments are passed by position, so no argument name is written.
  */
object Snippet:

  /** The imports every snippet takes as given and its header does not list: `ApiRequest` and the
    * package of the core set's generated classes.
    */
  val Prelude: Vector[String] =
    Vector(classOf[ApiRequest].getName, s"${classOf[QueryParams].getPackageName}.*")

  /** The packages the prelude imports whole. */
  private val PreludePackages = Set(classOf[QueryParams].getPackageName)

  private val ImportLine = "// import "
  private val CommentStart = " // "
  private val Indent = "  "
  private val Max = "max"

  /** The words the Scala 3 scanner reads as keywords wherever they stand
    * (`dotty.tools.dotc.parsing.Tokens.alphaKeywords`, `if` to `macro`); `end`, the last of that
    * range, is read as one only as an end marker. A name that is one goes in backticks.
    */
  private[apidocs] val HardKeywords: Set[String] = Set(
    "abstract",
    "case",
    "catch",
    "class",
    "def",
    "do",
    "else",
    "enum",
    "export",
    "extends",
    "false",
    "final",
    "finally",
    "for",
    "forSome",
    "given",
    "if",
    "implicit",
    "import",
    "lazy",
    "macro",
    "match",
    "new",
    "null",
    "object",
    "override",
    "package",
    "private",
    "protected",
    "return",
    "sealed",
    "super",
    "then",
    "this",
    "throw",
    "trait",
    "true",
    "try",
    "type",
    "val",
    "var",
    "while",
    "with",
    "yield"
  )

  /** Scala source that builds this request, with `SnippetOptions.Default`; see `Snippet`. */
  def render(request: ApiRequest, docs: ApiDocs): String =
    render(request, docs, SnippetOptions.Default)

  /** Scala source that builds this request; see `Snippet`. */
  def render(request: ApiRequest, docs: ApiDocs, options: SnippetOptions): String =
    render(request.action, request.params, docs, options)

  /** Scala source that builds a request of this action with these parameters; see `Snippet`. */
  def render(
      action: String,
      params: Vector[(String, ParamValue)],
      docs: ApiDocs,
      options: SnippetOptions
  ): String =
    val stated =
      RequestParams.lastValues(params.filterNot((name, _) => name == Layout.ActionName))
    val pairs =
      if options.redactSecrets then
        RequestParams.redacted(stated, Layout(Some(action), wires(stated), docs))
      else stated
    val layout = Layout(Some(action), wires(pairs), docs)
    val plan = layout.action match
      case None              => Plan.Unknown(pairs)
      case Some(actionOwner) => planned(actionOwner, layout, pairs)
    imports(plan).map(name => s"$ImportLine$name\n").mkString + code(plan, action, options)

  private def wires(pairs: Vector[(String, ParamValue)]): Vector[(String, String)] =
    pairs.map((name, value) => name -> Wire.of(value).getOrElse(""))

  // The plan of a snippet

  /** One expression of an argument or of a setter's argument, and whether it needs `Instant`. */
  private final case class Value(text: String, instant: Boolean)

  private enum Call:
    case Setter(name: String, args: Vector[Value], help: Option[DocText])
    case Fallback(wire: String, value: ParamValue, help: Option[DocText])

  private enum Segment:
    case Typed(owner: Owner, args: Vector[Value], calls: Vector[Call])
    case Raw(pairs: Vector[(String, ParamValue)])

  private enum Plan:
    /** An action the docs do not know, as its parameters. */
    case Unknown(pairs: Vector[(String, ParamValue)])

    /** The action alone. */
    case Single(action: Owner, segment: Segment)

    /** The action, the selected modules and the main module, each as its parameters. */
    case Combined(action: Owner, parts: Vector[Segment])

    def segments: Vector[Segment] = this match
      case Unknown(pairs)     => Vector(Segment.Raw(pairs))
      case Single(_, segment) => Vector(segment)
      case Combined(_, parts) => parts

    /** The action's module, whose class the snippet names. */
    def actionModule: Option[ModuleDoc] = this match
      case Unknown(_)         => None
      case Single(owner, _)   => Some(owner.module)
      case Combined(owner, _) => Some(owner.module)

  private def planned(
      actionOwner: Owner,
      layout: Layout,
      pairs: Vector[(String, ParamValue)]
  ): Plan =
    val owned = pairs.groupBy((name, _) => layout.ownerOf(name))
    def of(owner: Owner) = owned.getOrElse(Some(owner), Vector.empty)
    val others =
      (layout.selected ++ layout.main.toVector).map(owner => owner -> segment(owner, of(owner)))
    // The generator's class writes `generator={name}`: the action's own parameter is left out.
    val selecting = others
      .collect { case (owner, _: Segment.Typed) if owner.generator => owner }
      .flatMap(_.selectedBy)
      .toSet
    val actionPairs = of(actionOwner).filterNot((name, _) => selecting(name))
    val actionSegment = segment(actionOwner, actionPairs)
    val shown = others.collect {
      case (owner, typed: Segment.Typed)
          if owner.generator || typed.args.nonEmpty ||
            typed.calls.nonEmpty =>
        typed
      case (_, raw @ Segment.Raw(rawPairs)) if rawPairs.nonEmpty => raw
    }
    if shown.isEmpty then Plan.Single(actionOwner, actionSegment)
    else if actionPairs.isEmpty then Plan.Combined(actionOwner, shown)
    else Plan.Combined(actionOwner, actionSegment +: shown)

  /** A module's parameters as its class builds them, or as they are when the class cannot. */
  private def segment(owner: Owner, pairs: Vector[(String, ParamValue)]): Segment =
    val cls = identifier(owner.module.className)
    val byLocal = pairs.map((name, value) => owner.local(name) -> value).toMap
    val arguments = owner.module.parameters
      .filter(_.role == ParamRole.Argument)
      .sortBy(_.argumentPosition)
    val args = arguments.map(p => byLocal.get(p.wireName).flatMap(argument(cls, p, _)))
    if args.exists(_.isEmpty) then Segment.Raw(pairs)
    else
      val argumentNames = arguments.map(_.wireName).toSet
      val calls = pairs.collect {
        case (name, value) if !argumentNames(owner.local(name)) => call(cls, owner, name, value)
      }
      Segment.Typed(owner, args.flatten, calls)

  private def argument(cls: String, doc: ParamDoc, value: ParamValue): Option[Value] =
    for
      wire <- Wire.of(value)
      values <- if doc.multi then manyOf(cls, doc, wire) else one(cls, doc, wire).map(Vector(_))
    yield
      if doc.multi then
        Value(values.map(_.text).mkString("Seq(", ", ", ")"), values.exists(_.instant))
      else values.head

  private def call(cls: String, owner: Owner, wire: String, value: ParamValue): Call =
    val found = owner.lookup(wire)
    found
      .flatMap(setter(cls, _, value))
      .getOrElse(Call.Fallback(owner.local(wire), value, found.flatMap(_.doc.description)))

  private def setter(cls: String, found: Found, value: ParamValue): Option[Call] =
    val doc = found.doc
    val variables = found.variables.map(v => Value(literal(v), instant = false))
    def named(name: String, args: Vector[Value]) =
      Call.Setter(name, variables ++ args, doc.description)
    for
      wire <- Wire.of(value)
      if found.variables.size == doc.templateVars.size
      made <- setterOf(cls, doc, wire, named)
    yield made

  /** The setter call of a value in wire form, through `named(setter, arguments)`. */
  private def setterOf(
      cls: String,
      doc: ParamDoc,
      wire: String,
      named: (String, Vector[Value]) => Call
  ): Option[Call] = doc.kind match
    case ParamKind.Bool => Option.when(wire.isEmpty)(named(doc.setter, Vector.empty))
    case ParamKind.Limit if wire == Max     => doc.maxSetter.map(named(_, Vector.empty))
    case ParamKind.Limit | ParamKind.Upload =>
      one(cls, doc, wire).map(v => named(doc.setter, Vector(v)))
    case _ if doc.allSpecifier.contains(wire) && doc.allSetter.isDefined =>
      doc.allSetter.map(named(_, Vector.empty))
    case _ if doc.multi => manyOf(cls, doc, wire).map(named(doc.setter, _))
    case _              => one(cls, doc, wire).map(v => named(doc.setter, Vector(v)))

  /** The values of a multi-valued parameter, each of its kind; `None` when one is not, or when the
    * values would not be sent as this wire value (a value that holds U+001F, which the setter's
    * multi-value could not send, or a wire value MediaWiki reads as the same values but that is
    * written otherwise, such as a lone U+001F), so the value is kept as it is.
    */
  private def manyOf(cls: String, doc: ParamDoc, wire: String): Option[Vector[Value]] =
    val values = Wire.split(wire)
    if !Wire.of(ParamValue.Multi(values)).contains(wire) then None
    else
      val made = values.map(one(cls, doc, _))
      Option.when(made.forall(_.isDefined))(made.flatten)

  /** One value of its kind, as the setter takes it; `None` when it is not of its kind or would not
    * be sent as it is.
    */
  private def one(cls: String, doc: ParamDoc, wire: String): Option[Value] =
    def plain(text: String) = Value(text, instant = false)
    doc.kind match
      case ParamKind.Text(_) | ParamKind.Expiry => Some(plain(literal(wire)))
      case ParamKind.Integer                    =>
        wire.toLongOption.filter(_.toString == wire).map(n => plain(s"${n}L"))
      case ParamKind.Namespace | ParamKind.Limit =>
        wire.toIntOption.filter(_.toString == wire).map(n => plain(n.toString))
      case ParamKind.Timestamp =>
        Try(Instant.parse(wire)).toOption
          .filter(ParamsSupport.instant(_) == wire)
          .map(_ => Value(s"Instant.parse(${literal(wire)})", instant = true))
      case ParamKind.Enumeration =>
        doc.enumeration.flatMap { e =>
          e.values
            .find(_.wire == wire)
            .map(v => plain(s"$cls.${identifier(e.typeName)}.${identifier(v.caseName)}"))
            .orElse(Option.when(e.open && !e.internalValues.contains(wire))(plain(literal(wire))))
        }
      case ParamKind.Bool | ParamKind.Upload | ParamKind.Unknown(_) => None

  // Imports

  private def imports(plan: Plan): Vector[String] =
    val segments = plan.segments
    val typed = segments.collect { case t: Segment.Typed => t }
    val classes = (plan.actionModule.toVector ++ typed.map(_.owner.module)).collect {
      case m if !PreludePackages(m.packageName) => s"${m.packageName}.${m.className}"
    }
    val instant = typed.exists(t =>
      t.args.exists(_.instant) || t.calls.exists {
        case Call.Setter(_, args, _) => args.exists(_.instant)
        case _: Call.Fallback        => false
      }
    )
    val paramValue = segments.exists {
      case Segment.Raw(pairs)         => pairs.nonEmpty
      case Segment.Typed(_, _, calls) =>
        calls.exists {
          case _: Call.Fallback => true
          case _: Call.Setter   => false
        }
    }
    (classes ++
      Option.when(instant)(classOf[Instant].getName) ++
      Option.when(paramValue)(classOf[ParamValue].getName)).distinct.sorted

  // Writing

  private def code(plan: Plan, action: String, options: SnippetOptions): String = plan match
    case Plan.Unknown(pairs) =>
      val items = literal(action) +: pairs.map(pair)
      if options.comments && pairs.nonEmpty then
        items.map(Indent + _).mkString("ApiRequest(\n", ",\n", "\n)")
      else items.mkString("ApiRequest(", ", ", ")")
    case Plan.Single(_, typed: Segment.Typed) =>
      lines(typed, Terminal.Request, options).mkString("\n")
    case Plan.Single(owner, raw: Segment.Raw) =>
      s"${metaRequest(owner)}(${lines(raw, Terminal.Bare, options).mkString})"
    case Plan.Combined(owner, segments) =>
      val written = segments.map(s => lines(s, terminal(s), options))
      if !options.comments then
        s"${metaRequest(owner)}(${written.map(_.mkString).mkString(" ++ ")})"
      else
        val body = written.zipWithIndex.flatMap { (segmentLines, index) =>
          val last = index == written.size - 1
          val shifted = segmentLines.map(Indent + _)
          if last then shifted else shifted.init :+ (shifted.last + " ++")
        }
        (s"${metaRequest(owner)}(" +: body :+ ")").mkString("\n")

  /** `{Class}.meta.request`: the action's metadata, which builds the request as `toRequest` does.
    */
  private def metaRequest(action: Owner): String =
    s"${identifier(action.module.className)}.meta.request"

  private enum Terminal(val text: String):
    case Request extends Terminal(".toRequest")
    case Params extends Terminal(".toParams")
    case GeneratorParams extends Terminal(".toGeneratorParams")
    case Bare extends Terminal("")

  private def terminal(segment: Segment): Terminal = segment match
    case Segment.Typed(owner, _, _) if owner.generator => Terminal.GeneratorParams
    case _: Segment.Typed                              => Terminal.Params
    case _: Segment.Raw                                => Terminal.Bare

  /** A segment's lines: one without comments, else the class and each call on its own line, the
    * calls indented, each followed by its help's first sentence.
    */
  private def lines(segment: Segment, end: Terminal, options: SnippetOptions): Vector[String] =
    segment match
      case Segment.Raw(pairs) => Vector(pairs.map(pair).mkString("Vector(", ", ", ")"))
      case Segment.Typed(owner, args, calls) =>
        val head = s"${identifier(owner.module.className)}(${args.map(_.text).mkString(", ")})"
        val written = calls.map(c => "." + callText(c) -> help(c))
        if !options.comments then Vector(head + written.map((text, _) => text).mkString + end.text)
        else
          (head + comment(owner.module.description)) +:
            (written.map((text, h) => Indent + text + comment(h)) :+ (Indent + end.text))

  private def help(call: Call): Option[DocText] = call match
    case Call.Setter(_, _, h)   => h
    case Call.Fallback(_, _, h) => h

  private def callText(call: Call): String = call match
    case Call.Setter(name, args, _)    => s"${identifier(name)}(${args.map(_.text).mkString(", ")})"
    case Call.Fallback(wire, value, _) => s"param(${literal(wire)}, ${paramValue(value)})"

  private def pair(name: String, value: ParamValue): String =
    s"${literal(name)} -> ${paramValue(value)}"

  private def paramValue(value: ParamValue): String = value match
    case ParamValue.Single(v) => s"ParamValue.Single(${literal(v)})"
    case ParamValue.Multi(vs) => s"ParamValue.Multi(Seq(${vs.map(literal).mkString(", ")}))"
    case ParamValue.Flag      => "ParamValue.Flag"

  // Text

  /** The end of the first sentence: a full stop before a capital letter or at the end, but not the
    * one that ends "e.g." or "i.e." in any case ("E.G.", "I.e.").
    */
  private val SentenceEnd = Pattern.compile("(?<!\\b(?i:e\\.g|i\\.e))\\.(?=\\s+\\p{Lu}|$)")
  private val Spaces = Pattern.compile("\\s+")
  private val Colon = ":"
  private val FullStop = "."

  /** `// ` and the first sentence of the help's first block, on one line; `""` without help. */
  private def comment(text: Option[DocText]): String =
    text.flatMap(_.blocks.headOption).fold("") { block =>
      val words = DocText(Vector(block)).plain.codePoints.toArray
        .map(cp => if invisible(cp) then " " else Character.toString(cp))
        .mkString
      val flat = Spaces.matcher(words).replaceAll(" ").trim
      val matcher = SentenceEnd.matcher(flat)
      val sentence = if matcher.find() then flat.substring(0, matcher.end()) else flat
      // A text that introduces the values listed after it ends with a full stop instead.
      val ended = if sentence.endsWith(Colon) then sentence.dropRight(1) + FullStop else sentence
      if ended.isEmpty then "" else CommentStart + ended
    }

  /** A code point a literal or a comment must not hold as it is. */
  private def invisible(codePoint: Int): Boolean =
    Character.getType(codePoint) match
      case Character.CONTROL | Character.FORMAT | Character.LINE_SEPARATOR |
          Character.PARAGRAPH_SEPARATOR | Character.SURROGATE | Character.UNASSIGNED |
          Character.PRIVATE_USE =>
        true
      case _ => false

  /** A Scala string literal: `\` and `"` escaped, every `invisible` code point as `\uXXXX` (a
    * supplementary one as its two surrogates); any other character, non-ASCII too, as it is.
    */
  private[apidocs] def literal(text: String): String =
    text.codePoints.toArray
      .map { cp =>
        if cp == '\\' then "\\\\"
        else if cp == '"' then "\\\""
        else if invisible(cp) then
          Character.toChars(cp).map(c => "\\u%04x".formatLocal(Locale.ROOT, c.toInt)).mkString
        else Character.toString(cp)
      }
      .mkString("\"", "", "\"")

  /** A name as code: as it is when it is a plain identifier and no hard keyword, else in backticks.
    * Throws `IllegalArgumentException` for a name no backticks can hold.
    */
  private[apidocs] def identifier(name: String): String =
    val points = name.codePoints.toArray
    val plain = points.nonEmpty && Character.isUnicodeIdentifierStart(points.head) &&
      points.tail.forall(cp =>
        Character.isUnicodeIdentifierPart(cp) && !Character.isIdentifierIgnorable(cp)
      )
    if plain && !HardKeywords(name) then name
    else if points.isEmpty || points.exists(cp => cp == '`' || invisible(cp)) then
      throw IllegalArgumentException(s"apidocs: ${literal(name)} cannot be a Scala name")
    else s"`$name`"
