package ua.org.wikimedia.mediawiki4s.cli.mwx

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.apidocs.*
import ua.org.wikimedia.mediawiki4s.cli.{HelpLayout, Suggest, UsageError}

/** The tool's help: the root help, the parameters a command line accepts and the recorded examples
  * of a module. Every text is the tool's own or the recorded docs'; no value of a secret is shown.
  */
private[mediawiki4s] object Help:

  private val Program = CommandLine.Program
  private val Indent = "  "
  private val CommentMark = "# "
  private val FactSeparator = "; "
  private val SentenceEnd = ". "

  /** The most fields or parameters a line of the help names before it counts the rest. */
  private val MostShown = 6

  /** How `--print-code` writes a request, here and in `Run`: as a call of the typed bindings where
    * one expresses it, else over the params classes, each call on its own line with its help's
    * first sentence, secrets redacted.
    */
  val CodeOptions: SnippetOptions =
    SnippetOptions(comments = true, redactSecrets = true, typed = true)

  /** How `--print-code=raw` writes a request: always over the params classes, laid out and redacted
    * as `CodeOptions`.
    */
  val RawCodeOptions: SnippetOptions = SnippetOptions(comments = true)

  /** How the note of a request written raw starts; see [[rawNote]]. */
  private val RawNotePrefix = "// mwx: stays raw: "

  /** A request as `--print-code` writes it: the code, and `note` when the options asked for the
    * typed form and the request has none, so the code is the raw form.
    */
  final case class Code(note: Option[String], text: String)

  /** The request as code with these options (`Snippet.render`), with the reason it stays raw when
    * `options.typed` asked for the typed form and the request has none ([[rawNote]]).
    */
  def code(request: ApiRequest, facts: Facts, options: SnippetOptions): Code =
    if !options.typed then Code(None, Snippet.render(request, facts.docs, options))
    else
      Snippet.typed(request, facts.docs, options) match
        case Right(text)  => Code(None, text)
        case Left(reason) =>
          Code(
            Some(rawNote(reason)),
            Snippet.render(request, facts.docs, options.copy(typed = false))
          )

  /** Why a request that `--print-code` would write typed is written raw: one Scala line comment
    * (`// mwx: stays raw: {summary} (Snippet.NotTyped.{case})`), so the code still compiles when it
    * lands among the code, stderr and stdout merged.
    */
  def rawNote(reason: Snippet.NotTyped): String =
    s"$RawNotePrefix${reason.summary} (Snippet.NotTyped.${reason.productPrefix})"
  private val LineEnd = '\n'
  private val UploadMark = "@"

  /** The characters a word may hold unquoted in a POSIX shell. */
  private val Plain = "[A-Za-z0-9_@%+=:,./-]+".r

  private val UsageStart = "usage: "

  /** A command of the tool as help shows it: its name, the words after `mwx` it takes, its name in
    * the list of commands and what it does.
    */
  private final case class CommandDoc(name: String, line: String, cell: String, about: String)

  /** The tool's commands, in the order help lists them ([[CommandLine.Commands]]). */
  private val CommandDocs: Vector[CommandDoc] = Vector(
    CommandDoc(
      CommandLine.RequestName,
      s"${CommandLine.RequestName} {'query string' | -}",
      CommandLine.RequestName,
      "replay a request from its query string, as a log shows it; - reads it from stdin"
    ),
    CommandDoc(
      CommandLine.WhoAmIName,
      CommandLine.WhoAmIName,
      CommandLine.WhoAmIName,
      "show the account the session is: groups, rights and limits"
    ),
    CommandDoc(
      CommandLine.HelpName,
      s"${CommandLine.HelpName} [{action} [name=value]...]",
      CommandLine.HelpName,
      "this help; with an action and its words, the parameters they accept"
    ),
    CommandDoc(
      CommandLine.ExamplesName,
      s"${CommandLine.ExamplesName} {module path}",
      CommandLine.ExamplesName,
      s"MediaWiki's examples of a module as commands (with ${Options.PrintCode.flag}, as Scala)"
    ),
    CommandDoc(
      CommandLine.CompletionName,
      s"${CommandLine.CompletionName} ${CommandLine.InstallName} {bash|zsh|fish}",
      s"${CommandLine.CompletionName} ${CommandLine.InstallName}",
      "write the completion stub of a shell where the shell loads it"
    )
  )

  /** The usage lines, then the commands, the tool options and the actions of each set. */
  def root(facts: Facts, width: Int): Vector[String] =
    val usage =
      s"$UsageStart$Program {action} [name=value | name]... [--option]..." +:
        CommandDocs.map(doc => s"${" " * UsageStart.length}$Program ${doc.line}")
    val commands =
      ("{action}" -> "send a request of the action, its parameters as name=value words") +:
        CommandDocs.map(doc => doc.cell -> doc.about)
    val options = Options.Tool.map(option => optionCell(option) -> option.help)
    val inner = width - Indent.length
    val sets = facts.actions.flatMap(facts.action).groupBy(_.set)
    val actions = facts.docs.modules.map(_.set).distinct.filter(sets.contains).flatMap { set =>
      Vector("") ++ HelpLayout.section(
        s"actions ($set)",
        HelpLayout.columns(
          sets(set).map { doc =>
            val about = doc.description.fold("")(d => firstSentence(d.plain))
            doc.path -> (if shadowed(doc.path) then s"${replayOf(doc.path)}: $about" else about)
          },
          inner
        )
      )
    }
    usage ++ Vector("") ++ HelpLayout.section("commands", HelpLayout.columns(commands, inner)) ++
      Vector("") ++ HelpLayout.section("options", HelpLayout.columns(options, inner)) ++ actions

  /** The help of `name` when it is a command of the tool ([[CommandLine.Commands]]): its usage line
    * and what it does, and for a command that shadows an action of the docs (`help`), the replay
    * that reaches the action and the line that lists its parameters (`help help` with a word, which
    * [[forLine]] reads); none for any other word.
    */
  def forCommand(name: String, facts: Facts, width: Int): Option[Vector[String]] =
    CommandDocs.find(_.name == name).map { doc =>
      val reach =
        if facts.action(name).isDefined then
          HelpLayout.wrap(
            s"the action $name of the API: run it ${replayOf(name)}; its parameters: " +
              s"$Program ${CommandLine.HelpName} $name $ShadowedWord",
            width
          )
        else Vector.empty
      (s"$UsageStart$Program ${doc.line}" +: HelpLayout.wrap(doc.about, width)) ++ reach
    }

  /** A word that makes `help {command}` the help of the action a command shadows: `help`'s own
    * `modules`, naming the main module.
    */
  private val ShadowedWord = s"modules=${Layout.MainPath}"

  /** Whether a command of the tool has the action's name, so that only a replay reaches it. */
  private def shadowed(action: String): Boolean = CommandLine.Commands.contains(action)

  private def replayOf(action: String): String =
    s"through $Program ${CommandLine.RequestName} '${Layout.ActionName}=$action&...'"

  private def optionCell(option: ToolOption): String =
    val names = option.short.fold(option.flag)(short => s"-$short, ${option.flag}")
    option.value.fold(names)(value => s"$names $value")

  /** The help of `action` with its words: the action's description, then one section per module the
    * words select (the action, each selected module, `main`) listing each parameter with its kind,
    * values, default, limits, whether it is required, deprecated or secret, and the first sentence
    * of its description. An unknown action is refused with the nearest names, and so is a selecting
    * word's value the docs do not know, unless `allowUnknown` (`--unknown`), with which an action
    * the docs lack is told as one ([[lacking]]). An action that a command of the tool shadows
    * (`help`) is named with the replay that reaches it.
    */
  def forLine(
      action: String,
      words: Vector[Word],
      facts: Facts,
      width: Int,
      allowUnknown: Boolean
  ): Either[UsageError, Vector[String]] =
    facts.action(action) match
      case None if allowUnknown => Right(s"$Program $action" +: lacking(width))
      case None                 =>
        Left(UsageError(s"unknown action $action", Suggest.nearest(action, facts.actions)))
      case Some(doc) =>
        ParamReader.layout(action, words, facts, allowUnknown).map { layout =>
          val about = doc.description.fold(Vector.empty[String])(d => text(d.plain, width))
          val sections = layout.owners.flatMap(owner =>
            Vector("") ++ HelpLayout.section(
              title(owner),
              parameters(owner, facts, width) ++ feeding(owner, facts, width)
            )
          ) ++ everyAnswer(facts, width)
          val reach =
            if shadowed(action) then
              HelpLayout.wrap(
                s"the command $Program $action is the tool's own: run the action " +
                  replayOf(action),
                width
              )
            else Vector.empty
          (s"$Program $action" +: (reach ++ about)) ++ sections
        }

  /** What the tool does with an action the docs lack, given with `--unknown`. */
  private def lacking(width: Int): Vector[String] =
    HelpLayout.wrap(
      "an action the docs lack: its parameters are not checked, and with " +
        s"${Options.Unknown.flag} it is sent as a posted write, a dry run without " +
        s"${Options.Confirm.flag}",
      width
    )

  private def title(owner: Owner): String =
    owner.selectedBy.fold(owner.module.path) { by =>
      val names = if owner.generator then s"; its names take the prefix ${owner.prefix}" else ""
      s"${owner.module.path} ($by=${owner.module.name}$names)"
    }

  private def parameters(owner: Owner, facts: Facts, width: Int): Vector[String] =
    HelpLayout.columns(
      owner.module.parameters.map { param =>
        val wire = owner.prefix + param.wireName
        cell(param, wire) -> describe(
          param,
          wire,
          facts.links.fedBy(owner.module.path, param.wireName)
        )
      },
      width - Indent.length
    )

  /** The owner's own answer fields that feed a parameter, each with the parameters it feeds; none
    * for a generator, whose answer is the pages it gives.
    */
  private def feeding(owner: Owner, facts: Facts, width: Int): Vector[String] =
    val own = AnswerSource.Module(owner.module.path)
    val keys = if owner.generator then Vector.empty else owner.module.answerKeys
    val rows = keys.flatMap { key =>
      val links = facts.links.feeds(owner.module.path, key.path).filter(_.from.source == own)
      Option.when(links.nonEmpty)(keyCell(key) -> listed(links.map(target)))
    }
    if rows.isEmpty then Vector.empty
    else
      Vector("") ++ HelpLayout.section(
        "answer fields that feed other requests",
        HelpLayout.columns(rows, width - (Indent + Indent).length)
      )

  /** The keys that every module's answer may have, each with the parameters it feeds. */
  private def everyAnswer(facts: Facts, width: Int): Vector[String] =
    val rows = facts.docs.sharedAnswerKeys.flatMap { key =>
      val field = AnswerField(AnswerSource.Shared, key)
      val links = facts.links.all.filter(_.from == field)
      Option.when(links.nonEmpty)(keyCell(key) -> listed(links.map(target)))
    }
    if rows.isEmpty then Vector.empty
    else
      Vector("") ++ HelpLayout.section(
        "fields of every answer",
        HelpLayout.columns(rows, width - Indent.length)
      )

  private def keyCell(key: AnswerKey): String =
    val name = StepTemplate.kindName(key.kind)
    s"${key.path} (${if Conditions.isUser(key.kind) then s"a $name" else name})"

  /** A parameter a field feeds: its wire name, with its module's path when another module's, the
    * values its case sends beside it, the condition, and whether it holds on any wiki.
    */
  private def target(link: Link): String =
    val name =
      if link.from.source == AnswerSource.Module(link.to.module) then link.to.wireName
      else s"${link.to.module} ${link.to.wireName}"
    val fixed = link.to.inCase
      .filter(_.fixed.nonEmpty)
      .fold("")(c => c.fixed.map((wire, value) => s"$wire=$value").mkString(" (", ", ", ")"))
    val when = link.condition.fold("")(c => " " + condition(c))
    val across = if link.acrossWikis then " (on any wiki)" else ""
    name + fixed + when + across

  private def condition(c: LinkCondition): String = c match
    case LinkCondition.FileNamespace              => "when its namespace is File"
    case LinkCondition.CategoryNamespace          => "when its namespace is Category"
    case LinkCondition.RequestNamespace           => "in the namespace the request names"
    case LinkCondition.FileNamespaceWithoutPrefix =>
      "when its namespace is File, without the prefix"
    case LinkCondition.CategoryNamespaceWithoutPrefix =>
      "when its namespace is Category, without the prefix"
    case LinkCondition.WithoutPrefix         => "without its namespace's prefix"
    case LinkCondition.WithPrefix            => "with its namespace's prefix added"
    case LinkCondition.UserForms(takes)      => s"when it is ${formsOf(takes)}"
    case LinkCondition.ValidUserForms(takes) => s"when it is ${formsOf(takes)}, a valid one"

  private def formsOf(takes: Set[UserType]): String =
    oneOf(UserForms.collect { case (form, name) if takes(form) => name })

  /** The names as a list: `a`, `a or b`, `a, b or c`. */
  private def oneOf(names: Vector[String]): String = names match
    case first :+ last if first.nonEmpty => s"${first.mkString(", ")} or $last"
    case _                               => names.mkString

  /** The forms of whoever did something, as help names them. */
  private val UserForms = Vector(
    UserType.Name -> "a name",
    UserType.Temp -> "a temporary account",
    UserType.Ip -> "an IP address",
    UserType.Interwiki -> "an imported author"
  )

  /** The fields that feed a parameter, the keys of every answer first, by the condition they need:
    * those that need none first.
    */
  private def fedBy(links: Vector[Link]): Option[String] =
    Option.when(links.nonEmpty) {
      val (shared, own) = links.partition(_.from.source == AnswerSource.Shared)
      (shared ++ own)
        .groupBy(_.condition)
        .toVector
        .sortBy((c, _) => c.fold(-1)(_.ordinal))
        .map { (c, found) =>
          val head = c.fold("fed by: ")(c => s"fed by, ${condition(c)}: ")
          head + listed(found.map(source).distinct)
        }
        .mkString(FactSeparator)
    }

  private def source(link: Link): String = link.from.source match
    case AnswerSource.Module(path) => s"$path ${link.from.key.path}"
    case AnswerSource.Shared       => link.from.key.path

  /** At most `MostShown` items, then how many more there are. */
  private def listed(items: Vector[String]): String =
    if items.size <= MostShown then items.mkString(", ")
    else items.take(MostShown).mkString(", ") + s" and ${items.size - MostShown} more"

  private def cell(param: ParamDoc, wire: String): String =
    if param.kind == ParamKind.Bool || param.role == ParamRole.Session then wire else s"$wire="

  private def describe(param: ParamDoc, wire: String, feeds: Vector[Link]): String =
    if param.role == ParamRole.Session then "filled by the session"
    else
      val facts = Vector(
        Some(kind(param)),
        Option.when(param.multi)("several values joined by |"),
        param.enumeration.map(e =>
          "values: " + e.values
            .map(v => if v.deprecated then s"${v.wire} (deprecated)" else v.wire)
            .mkString(", ")
        ),
        param.allSpecifier.map(all => s"$all for all"),
        param.default.filter(_.nonEmpty).map(default => s"default: $default"),
        range(param),
        Option
          .when(param.multi)(param.lowLimit)
          .flatten
          .map(low =>
            s"at most $low values" + param.highLimit.fold("")(h => s" ($h with high limits)")
          ),
        param.maxBytes.map(n => s"at most $n bytes"),
        param.maxChars.map(n => s"at most $n characters"),
        Option.when(param.required)("required"),
        Option.when(param.deprecated)("deprecated"),
        Option.when(ParamReader.secret(wire, Some(param)))(
          s"secret: set ${ParamReader.variable(wire)}"
        ),
        fedBy(feeds)
      ).flatten.mkString(FactSeparator)
      param.description.fold(facts)(d => facts + SentenceEnd + firstSentence(d.plain))

  private def kind(param: ParamDoc): String = param.kind match
    case ParamKind.Text(name)    => name
    case ParamKind.Integer       => "integer"
    case ParamKind.Namespace     => "namespace number"
    case ParamKind.Limit         => "limit: a number or max"
    case ParamKind.Bool          => "flag: give it bare"
    case ParamKind.Timestamp     => "timestamp"
    case ParamKind.Expiry        => "expiry"
    case ParamKind.Upload        => s"file: ${UploadMark}{path}"
    case ParamKind.Enumeration   => "one of the values"
    case ParamKind.Unknown(name) => name

  private def range(param: ParamDoc): Option[String] =
    val high = param.highMax.filterNot(param.max.contains).fold("")(h => s" ($h with high limits)")
    (param.min, param.max) match
      case (Some(min), Some(max)) => Some(s"from $min to $max$high")
      case (Some(min), None)      => Some(s"at least $min")
      case (None, Some(max))      => Some(s"at most $max$high")
      case (None, None)           => None

  /** The text up to the end of its first sentence or line. */
  private def firstSentence(text: String): String =
    val line = text.strip.takeWhile(_ != LineEnd)
    line.indexOf(SentenceEnd) match
      case -1 => line
      case at => line.substring(0, at + 1)

  /** A text of several lines, each wrapped to `width`, its blank lines kept. */
  private def text(plain: String, width: Int): Vector[String] =
    plain.strip.linesIterator.toVector.flatMap { line =>
      if line.isBlank then Vector("") else HelpLayout.wrap(line, width)
    }

  /** The recorded examples of the module at `path`, each as a command line (values quoted for a
    * POSIX shell when needed) with its description and, with `code`, the request as Scala code
    * written with those options ([[code]]; [[CodeOptions]] or [[RawCodeOptions]]), under the note
    * of [[rawNote]] when it was to be typed and stays raw. The parameters the library sets itself
    * are left out, and a secret is named with its variable instead of its value. An example of an
    * action that a command of the tool shadows (`help`), or without an action, is a replay of its
    * query (`mwx request '…'`). An unknown path is refused with the nearest paths.
    */
  def examples(
      path: String,
      facts: Facts,
      code: Option[SnippetOptions],
      width: Int
  ): Either[UsageError, Vector[String]] =
    facts.docs.module(path) match
      case None =>
        Left(
          UsageError(s"unknown module $path", Suggest.nearest(path, facts.docs.modules.map(_.path)))
        )
      case Some(doc) if doc.examples.isEmpty => Right(Vector(s"no recorded examples for $path"))
      case Some(doc)                         =>
        Right(
          doc.examples
            .map(example(_, facts, code, width))
            .reduce((before, next) => before ++ Vector("") ++ next)
        )

  private def example(
      doc: ExampleDoc,
      facts: Facts,
      code: Option[SnippetOptions],
      width: Int
  ): Vector[String] =
    val params = Query.parse(doc.query, facts.docs)
    val about = doc.description.toVector.flatMap(d =>
      text(d.plain, width - Indent.length - CommentMark.length).map(Indent + CommentMark + _)
    )
    params.collectFirst {
      case (Layout.ActionName, ParamValue.Single(action)) if action.nonEmpty => action
    } match
      case None         => replay(doc.query) +: about
      case Some(action) =>
        val kept = params.filterNot((name, _) => name == Layout.ActionName || Replay.Dropped(name))
        val layout =
          Layout(Some(action), kept.map((name, value) => name -> Replay.wire(value)), facts.docs)
        def secret(name: String) = ParamReader.secret(name, layout.lookup(name).map(_.doc))
        val secrets = kept.filter((name, _) => secret(name))
        val words = kept.filterNot((name, _) => secret(name))
        val command =
          if shadowed(action) then replay(doc.query)
          else
            (s"$Program $action" +: words.map { (name, value) =>
              word(name, value, layout.lookup(name).exists(_.doc.kind == ParamKind.Upload))
            }).mkString(" ")
        val notes =
          if shadowed(action) then Vector.empty
          else
            secrets.map((name, _) => s"$Indent$CommentMark$name: set ${ParamReader.variable(name)}")
        // The note goes above the example's code, on stdout with it: on stderr it would part from
        // its example.
        val lines = code.toVector.flatMap { options =>
          val written = Help.code(ApiRequest(action, kept), facts, options)
          (written.note.toVector ++ written.text.linesIterator).map(Indent + _)
        }
        (command +: about) ++ notes ++ lines

  /** The example as a replay of its query, a secret by name's value redacted. */
  private def replay(query: String): String =
    s"$Program ${CommandLine.RequestName} ${quote(Redact.query(query))}"

  /** A parameter as a word of the command line. */
  private def word(name: String, value: ParamValue, upload: Boolean): String = value match
    case ParamValue.Flag => quote(name)
    case other           =>
      val wire = Replay.wire(other)
      val shown = if upload && wire.startsWith(UploadMark) then UploadMark + wire else wire
      if Plain.matches(name) then s"$name=${quote(shown)}" else quote(s"$name=$shown")

  /** The text as one word of a POSIX shell: as it is when it is plain, in single quotes when it
    * holds no control character, else in dollar-single quotes (`$'a\nb'`), so a word stays on one
    * line.
    */
  private def quote(text: String): String =
    if text.isEmpty || Plain.matches(text) then text
    else if !text.exists(_.isControl) then "'" + text.replace("'", "'\\''") + "'"
    else
      "$'" + text.flatMap {
        case '\\'             => "\\\\"
        case '\''             => "\\'"
        case '\n'             => "\\n"
        case '\t'             => "\\t"
        case '\r'             => "\\r"
        case c if c.isControl => f"\\u${c.toInt}%04x"
        case c                => c.toString
      } + "'"
