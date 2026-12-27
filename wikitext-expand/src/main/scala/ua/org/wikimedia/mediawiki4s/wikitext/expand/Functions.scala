package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.wikitext.{Argument, Part}

/** What a parser function gives. */
private[expand] enum Result:

  /** A text that is put in as it is. */
  case Text(text: String)

  /** A text that is read as a page's, with the arguments of the call. */
  case Wikitext(text: String)

  /** Nothing: the name is taken for a page's. */
  case NotFound

/** An argument that is taken apart at its `=`; its value is expanded each time it is asked for. */
private[expand] final class NamedValue(argument: Argument, frame: Frame):

  def isNamed: Boolean = argument.name.isDefined

  /** The name, `None` for an argument without a `=`. */
  def name: Option[String] = argument.name.map(expanded)

  def value: String = expanded(argument.value)

  private def expanded(part: Part): String = Php.trimmed(frame.expand(part))

/** A call of a parser function: `first` is what stands after the `:`. An argument is expanded each
  * time it is asked for, and not before, as MediaWiki's functions do: `#if` leaves alone the one
  * that it does not take.
  */
private[expand] final class FunctionCall(
    val first: String,
    arguments: Vector[Argument],
    frame: Frame
):
  def run: Run = frame.run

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

  private val ById: Map[String, FunctionCall => Result] =
    Conditions.ById ++ TagFunction.ById ++ Times.ById ++
      Vector(
        Conditions.Plain,
        Paths.ById,
        Numbers.ById,
        PageNames.ById,
        Texts.ById,
        Urls.ById,
        Words.ById,
        PageFacts.ById
      )
        .reduce(_ ++ _)
        .map((id, function) => id -> withAllExpanded(function))

  private def withAllExpanded(function: PlainCall => Result): FunctionCall => Result =
    call => function(PlainCall(call.run, call.first, (1 until call.size).map(call(_)).toVector))

  def result(id: String, call: FunctionCall): Result =
    ById.getOrElse(id, throw Unsupported(Problem.Kind.NoFunction(id)))(call)

/** The variables by MediaWiki's ids. */
private[expand] object Variables:

  private val ById: Map[String, Run => String] =
    PageNames.Variables ++ Texts.Variables ++ Urls.Variables ++ Clock.Variables ++
      Times.Variables ++ PageFacts.Variables

  def text(id: String, run: Run): String =
    ById.getOrElse(id, throw Unsupported(Problem.Kind.NoVariable(id)))(run)
