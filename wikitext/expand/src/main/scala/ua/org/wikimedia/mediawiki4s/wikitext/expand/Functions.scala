package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.{Argument, Part}

/** What a parser function gives. */
private[expand] enum Result:

  /** A text that is put in as it is. */
  case Text(text: String)

  /** A text that is read as a page's, with the arguments of the call. */
  case Wikitext(text: String)

  /** The same of a part of `page`, whose sections its headings begin. */
  case PartOf(page: PageTitle, text: String)

  /** The same of a message, with `values` in its places. */
  case Message(text: MessageText, values: Vector[String])

  /** Nothing: the name is taken for a page's. */
  case NotFound

/** An argument that is taken apart at its `=`; its value is expanded each time it is asked for. */
private[expand] final class NamedValue(argument: Passed, frame: Frame):

  def isNamed: Boolean = argument match
    case written: Argument => written.name.isDefined
    case ready: Ready      => ready.isNamed

  /** The name, `None` for an argument without a `=`. */
  def name: Option[String] = argument match
    case written: Argument => written.name.map(expanded)
    case ready: Ready      => Option.when(ready.isNamed)(Php.trimmed(ready.name))

  def value: String = argument match
    case written: Argument => expanded(written.value)
    case ready: Ready      => Php.trimmed(ready.value)

  private def expanded(part: Part): String = Php.trimmed(frame.expand(part))

/** A call of a parser function: `first` is what stands after the `:`. An argument is expanded each
  * time it is asked for, and not before, as MediaWiki's functions do: `#if` leaves alone the one
  * that it does not take.
  */
private[expand] final class FunctionCall(
    val first: String,
    arguments: Vector[Passed],
    val frame: Frame
):
  def run: Run = frame.run

  /** Keeps `tag`, which the call makes, and gives its mark. */
  def markOf(tag: Tag): String = frame.markOf(tag)

  /** How many arguments there are, `first` among them. */
  def size: Int = arguments.size + 1

  /** Argument `n`, from 0, with its name when it has one; empty when there is none. */
  def apply(n: Int): String =
    if n == 0 then first else Php.trimmed(whole(n))

  /** Argument `n`, from 1, with the blanks around it. */
  def whole(n: Int): String = arguments.lift(n - 1).fold("")(frame.expand)

  /** Argument `n` if `holds`, else the one after it. */
  def choice(n: Int, holds: Boolean): String = apply(if holds then n else n + 1)

  /** Whether there is an argument `n`. */
  def has(n: Int): Boolean = n < size

  /** Argument `n`, from 1. */
  def named(n: Int): NamedValue = NamedValue(arguments(n - 1), frame)

  /** Runs the function of a module that this call names (`ScribuntoHooks::invokeHook`). */
  def script: String =
    val unnamed = Iterator.from(1)
    val passed = arguments
      .drop(1)
      .map:
        case ready: Ready if !ready.isNamed => ready.copy(name = unnamed.next().toString)
        case other                          => other
    val caller = ScriptFrame(frame, None)
    if has(1) then run.scripts.invoke(first, apply(1), passed, caller)
    else run.scripts.withoutFunction

  /** Runs the function `id` of an extension. */
  def ofExtension(id: String): String =
    val passed = ScriptFrame(frame, None).child(None, arguments)
    run.scripts.function(id, ExtensionCall(first, passed))

/** A call of a function that MediaWiki gives all its arguments ready, those too that it does not
  * use: `first` stands after the `:`, `rest` are the others.
  */
private[expand] final class PlainCall(val run: Run, val first: String, val rest: Vector[String]):

  /** Argument `n`, from 0, empty when there is none. */
  def apply(n: Int): String = if n == 0 then first else rest.lift(n - 1).getOrElse("")

  /** Whether there is an argument `n`. */
  def has(n: Int): Boolean = n <= rest.size

/** The parser functions by MediaWiki's ids. */
private[expand] object Functions:

  /** Runs a module. */
  val Invoke: String = "invoke"

  private val ById: Map[String, FunctionCall => Result] =
    Map[String, FunctionCall => Result](Invoke -> (call => Result.Text(call.script))) ++
      Conditions.ById ++ TagFunction.ById ++ Times.ById ++
      CoordinatesFunction.ById ++ LabeledSections.ById ++
      Vector(
        Conditions.Plain,
        Paths.ById,
        Numbers.ById,
        PageNames.ById,
        Texts.ById,
        Urls.ById,
        Words.ById,
        PageFacts.ById,
        FileAddress.ById,
        FormattedDates.ById,
        Protection.ById,
        RevisionFacts.ById,
        NumberFunctions.ById,
        Silent.ById,
        LabeledSections.UnderHeading
      )
        .reduce(_ ++ _)
        .map((id, function) => id -> withAllExpanded(function))

  private def withAllExpanded(function: PlainCall => Result): FunctionCall => Result =
    call => function(PlainCall(call.run, call.first, (1 until call.size).map(call(_)).toVector))

  def result(id: String, call: FunctionCall): Result =
    ById.get(id) match
      case Some(function)                           => function(call)
      case None if call.run.scripting.functions(id) => Result.Wikitext(call.ofExtension(id))
      case None => throw Unsupported(Problem.Kind.NoFunction(id))

/** The variables by MediaWiki's ids. */
private[expand] object Variables:

  private val ById: Map[String, Run => String] =
    PageNames.Variables ++ Texts.Variables ++ Urls.Variables ++ Clock.Variables ++
      Times.Variables ++ PageFacts.Variables ++ RevisionFacts.Variables ++
      NumberFunctions.Variables ++ Silent.Variables

  def text(id: String, run: Run): String =
    ById.get(id) match
      case Some(variable)                      => variable(run)
      case None if run.scripting.variables(id) => run.scripts.variable(id)
      case None                                => throw Unsupported(Problem.Kind.NoVariable(id))
