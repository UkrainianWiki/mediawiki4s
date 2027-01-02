package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.{Argument, Node, Wikitext}

import Frame.Item
import Problem.Kind

/** What comes in the place of a call or a parameter: a text, or items to be expanded there. */
private[expand] enum Replacement:
  case Text(text: String)
  case Items(items: Iterator[Item])

private[expand] object Substitution:

  /** What `parameter` stands for in `frame` (`Parser::argSubstitution`). */
  def of(parameter: Node.Parameter, frame: Frame): Replacement =
    val written = frame.expand(parameter.name)
    frame.argument(Php.trimmed(written)) match
      case Some(value) if frame.run.takesArgument(value) => Replacement.Text(value)
      case Some(value) => Replacement.Items(Iterator(value, ArgumentOmitted))
      case None        =>
        // What a page to be saved has outside its templates is for who reads it later.
        val fallback = parameter.defaults.headOption.filterNot: _ =>
          frame.run.purpose == Purpose.Saving && frame.isPage
        fallback match
          case Some(default) => Replacement.Items(Frame.items(default))
          case None          => asWritten("{{{", written, parameter.defaults, "}}}")

  private val ArgumentOmitted =
    "<!-- WARNING: argument omitted, expansion size too large -->"

  def of(call: Node.Template, frame: Frame): Replacement = Substitution(call, frame).replacement

  /** Stops at a page that no [[PageSource]] has. */
  def refuseElsewhere(title: Title): Unit =
    title.interwiki.foreach(name => throw Unsupported(Kind.OtherWiki(name)))
    if title.ns == Namespace.Special then throw Unsupported(Kind.SpecialPage(title.text.value))

  private def asWritten(
      open: String,
      name: String,
      arguments: Vector[Argument],
      close: String
  ): Replacement =
    Replacement.Items(
      Iterator(open, name) ++
        arguments.iterator.flatMap(argument => Iterator("|") ++ Frame.items(argument)) ++
        Iterator(close)
    )

/** What the name of a call turns out to be. */
private[expand] enum Called:

  /** No call: it stays as it is, but for what is in it. */
  case Unchanged
  case Variable(id: String)

  /** @param text
    *   the name without the words before it, for a page's when the function takes it for one
    * @param isPlain
    *   whether the text is to be shown as it is (`msgnw:`)
    */
  case Function(id: String, first: String, text: String, isPlain: Boolean)
  case Page(title: Title, name: PageTitle, isPlain: Boolean)

private[expand] object Called:

  /** Reads `whole`, in the order of `Parser::braceSubstitution`. */
  def read(whole: String, hasArguments: Boolean, run: Run): Called =
    val syntax = run.site.syntax
    def after(word: String, text: String) = syntax.afterWord(word, text).getOrElse(text)
    val substituted = syntax.afterWord("subst", whole)
    val isCall =
      if run.purpose == Purpose.Saving then
        substituted.isDefined || syntax.afterWord("safesubst", whole).isDefined
      else substituted.isEmpty
    if !isCall then Unchanged
    else
      val name = Php.trimmed(substituted.getOrElse(after("safesubst", whole)))
      Option
        .when(!hasArguments)(syntax.variableId(name))
        .flatten
        .map(Variable(_))
        .getOrElse:
          val plain = syntax.afterWord("msgnw", name)
          val called = after("raw", plain.getOrElse(after("msg", name)))
          function(called, plain.isDefined, run).getOrElse(page(called, plain.isDefined, run))

  private def function(text: String, isPlain: Boolean, run: Run): Option[Called] =
    val colon = text.indexWhere(char => char == ':' || char == '\uff1a')
    Option
      .when(colon >= 0)(run.site.syntax.functionId(text.substring(0, colon)))
      .flatten
      .map(Function(_, Php.trimmed(text.substring(colon + 1)), text, isPlain))

  /** The page called `text`. */
  def page(text: String, isPlain: Boolean, run: Run): Called =
    val target = run.titles.onPage(run.page, text)
    val namespace = if target == text then Namespace.Template else run.page.ns
    run.titles
      .read(target, namespace)
      .fold(Unchanged)(title => Page(title, run.titles.pageTitle(title), isPlain))

/** One call (`Parser::braceSubstitution`). */
private final class Substitution(call: Node.Template, frame: Frame):

  private val run = frame.run
  private val syntax = run.site.syntax
  private val written = frame.expand(call.name)
  private val whole = Php.trimmed(written)

  def replacement: Replacement = of(run.called(whole, call.arguments.nonEmpty))

  private def of(called: Called): Replacement = called match
    case Called.Unchanged                          => unchanged
    case Called.Variable(id)                       => finished(Variables.text(id, run))
    case Called.Function(id, first, text, isPlain) =>
      Functions.result(id, FunctionCall(first, call.arguments, frame)) match
        case Result.Text(result)     => finished(result, isPlain, None)
        case Result.Wikitext(result) => finished(read(result, frame.title, isPlain), isPlain, None)
        case Result.PartOf(page, result) =>
          finished(read(result, page, isPlain), isPlain, None)
        case Result.Message(message, values) =>
          finished(filled(message, values, isPlain), isPlain, None)
        case Result.NotFound => of(Called.page(text, isPlain, run))
    case Called.Page(title, name, isPlain) =>
      textOf(title, name, isPlain).fold(unchanged)(finished(_, isPlain, Some(name)))

  private def unchanged: Replacement =
    Substitution.asWritten("{{", written, call.arguments, "}}")

  /** The text of `message`, no more of it than is needed to see that it has no room. */
  private def filled(message: MessageText, values: Vector[String], isPlain: Boolean): String =
    if isPlain || message.isPlain(values) then
      // The names of its arguments are expanded all the same.
      frame.called("", frame.title, call.arguments, startsLine = false): Unit
      run.counted(message.filled(values, run.roomForTemplate + 1))
    else
      val document = run.messages.document(message, values)
      frame.called(document, call).called(document.nodesWithoutLinks.iterator)

  /** A text that a function gives to be read as that of `page`. */
  private def read(text: String, page: PageTitle, isPlain: Boolean): String =
    val document = Wikitext.parse(text, syntax)
    val opened = frame.called(document, page, call)
    if isPlain then run.counted(text) else opened.called(document.nodesWithoutLinks.iterator)

  /** `None` for a page that is not there, when the text is to be saved. */
  private def textOf(title: Title, name: PageTitle, isPlain: Boolean): Option[String] =
    if frame.depth >= run.limits.templateDepth then
      run.note(Kind.OverLimit("templateDepth"))
      val limit = run.limits.templateDepth.toString
      Some(Marks.errorSpan(run.notice("parser-template-recursion-depth-warning", limit)))
    else
      Substitution.refuseElsewhere(title)
      val reached = run.pages.template(title, name)
      val page = reached.name
      if frame.isOpen(page) then
        reached.page.foreach(frame.called(_, page, call))
        Some(Marks.errorSpan(run.notice("parser-template-loop-warning", name.value)))
      else
        if reached.page.isEmpty then run.missing(name)
        reached.page
          .map: document =>
            val opened = frame.called(document, page, call)
            if isPlain then run.counted(document.source) else opened.whole(document, name)
          .orElse(Option.unless(run.purpose == Purpose.Saving)(link(name.value)))

  private def link(name: String): String = s"[[:$name]]"

  private def finished(text: String): Replacement = finished(text, isPlain = false, None)

  /** `text` as it is put in for the call of `page`, or of what is no page. */
  private def finished(text: String, isPlain: Boolean, page: Option[PageTitle]): Replacement =
    val put = if isPlain then run.escaped(text) else text
    val line = if !isPlain && beginsLine(text) && !frame.isAtLineStart(call) then "\n" else ""
    if run.takesTemplate(line, put) then Replacement.Items(Iterator(line, put))
    else
      val name = page.fold(whole.stripPrefix(":"))(_.value)
      Replacement.Text(s"${link(name)}${run.marks.omitted()}")

  /** Whether `text` begins with what means something only at the start of a line. */
  private def beginsLine(text: String): Boolean =
    text.startsWith("{|") || (text.nonEmpty && ":;#*".indexOf(text.charAt(0)) >= 0)
