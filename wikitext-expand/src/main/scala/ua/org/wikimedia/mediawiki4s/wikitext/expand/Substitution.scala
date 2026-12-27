package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}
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
      case Some(value) => Replacement.Text(s"$value$ArgumentOmitted")
      case None        =>
        parameter.defaults.headOption match
          case Some(default) => Replacement.Items(Frame.items(default))
          case None          => asWritten("{{{", written, Vector.empty, "}}}")

  private val ArgumentOmitted =
    "<!-- WARNING: argument omitted, expansion size too large -->"

  def of(call: Node.Template, frame: Frame): Replacement = Substitution(call, frame).replacement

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

/** One call, read in the order of `Parser::braceSubstitution`. */
private final class Substitution(call: Node.Template, frame: Frame):

  private val run = frame.run
  private val syntax = run.site.syntax
  private val written = frame.expand(call.name)
  private val whole = Php.trimmed(written)

  def replacement: Replacement =
    if syntax.afterWord("subst", whole).isDefined then unchanged
    else
      val name = Php.trimmed(after("safesubst", whole))
      Option
        .when(call.arguments.isEmpty)(syntax.variableId(name))
        .flatten
        .fold(otherThanVariable(name))(id => finished(Variables.text(id, run)))

  private def unchanged: Replacement =
    Substitution.asWritten("{{", written, call.arguments, "}}")

  private def after(word: String, text: String): String =
    syntax.afterWord(word, text).getOrElse(text)

  private def otherThanVariable(name: String): Replacement =
    val plain = syntax.afterWord("msgnw", name)
    val called = after("raw", plain.getOrElse(after("msg", name)))
    function(called, plain.isDefined).getOrElse(page(called, plain.isDefined))

  /** The text of a parser function; `None` when `name` calls none.
    *
    * @param isPlain
    *   whether the text is to be shown as it is (`msgnw:`)
    */
  private def function(name: String, isPlain: Boolean): Option[Replacement] =
    val colon = name.indexWhere(char => char == ':' || char == '\uff1a')
    Option
      .when(colon >= 0)(syntax.functionId(name.substring(0, colon)))
      .flatten
      .flatMap: id =>
        val first = Php.trimmed(name.substring(colon + 1))
        Functions.result(id, FunctionCall(first, call.arguments, frame)) match
          case Result.Text(text)     => Some(finished(text, isPlain, None))
          case Result.Wikitext(text) => Some(finished(read(text, isPlain), isPlain, None))
          case Result.NotFound       => None

  /** A text that a function gives to be read as a page's. */
  private def read(text: String, isPlain: Boolean): String =
    val document = Wikitext.parse(text, syntax)
    val opened = frame.called(document, call.arguments)
    if isPlain then run.counted(text) else opened.expand(document.nodesWithoutLinks.iterator)

  private def page(name: String, isPlain: Boolean): Replacement =
    val target = run.titles.onPage(run.page, name)
    val namespace = if target == name then Namespace.Template else run.page.ns
    run.titles
      .read(target, namespace)
      .fold(unchanged)(title => finished(textOf(title, isPlain), isPlain, Some(title)))

  private def textOf(title: Title, isPlain: Boolean): String =
    if frame.depth >= run.limits.templateDepth then
      run.note(Kind.OverLimit("templateDepth"))
      val limit = run.limits.templateDepth.toString
      Marks.errorSpan(run.notice("parser-template-recursion-depth-warning", limit))
    else
      title.interwiki.foreach(name => throw Unsupported(Kind.OtherWiki(name)))
      if title.ns == Namespace.Special then throw Unsupported(Kind.SpecialPage(title.text.value))
      val name = run.titles.pageTitle(title)
      val reached = run.pages.template(title)
      val page = run.titles.pageTitle(reached.title)
      if frame.isOpen(page) then
        reached.page.foreach(frame.called(_, page, call.arguments))
        Marks.errorSpan(run.notice("parser-template-loop-warning", name.value))
      else
        reached.page.fold(link(name.value)): document =>
          val opened = frame.called(document, page, call.arguments)
          if isPlain then run.counted(document.source) else opened.whole(document, name)

  private def link(name: String): String = s"[[:$name]]"

  private def finished(text: String): Replacement = finished(text, isPlain = false, None)

  /** `text` as it is put in for the call of `title`, or of what is no page. */
  private def finished(text: String, isPlain: Boolean, title: Option[Title]): Replacement =
    val put =
      if isPlain then Escaping.wikitext(text, syntax.words.protocols)
      else if beginsLine(text) && !frame.isAtLineStart(call) then s"\n$text"
      else text
    if run.takesTemplate(put) then Replacement.Text(put)
    else
      val name = title.fold(whole.stripPrefix(":"))(run.titles.format)
      Replacement.Text(s"${link(name)}${Marks.Omitted}")

  /** Whether `text` begins with what means something only at the start of a line. */
  private def beginsLine(text: String): Boolean =
    text.startsWith("{|") || (text.nonEmpty && ":;#*".indexOf(text.charAt(0)) >= 0)
