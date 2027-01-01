package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.HashSet

/** Finds the parameters that a template is given more than once, also one of another wiki or one
  * that is known only by the page which calls it, as in `{{/a}}`. A function may get one name for
  * several values, as `{{#switch:}}` does, and what a name with a call in it is only the wiki
  * knows.
  *
  * Calls stand in one another, in names and in values. So a name with a call in it is never read,
  * and values are compared letter by letter, which costs no more than the shorter one is long.
  */
private[wikitext] object DoubledParameterFaults:

  def in(page: Document): Vector[Fault] =
    for
      call <- page.templates
      arguments = call.plain.arguments
      if arguments.sizeIs > 1 && mayRepeat(page, arguments) && isOfTemplate(call)
      (name, all) <- byName(page, arguments)
      if all.sizeIs > 1
    yield Fault(
      FaultKind.DoubledParameter(name, areSame(page, all)),
      spanOf(all.last),
      all.init.map(spanOf)
    )

  private def isOfTemplate(call: TemplateCall): Boolean = call.called match
    case _: CalledName.Page | CalledName.Elsewhere                       => true
    case CalledName.Function | CalledName.Unread | CalledName.Impossible => false

  /** Whether two names may be the same: told fast, since few calls repeat one. The number of an
    * argument without a name may be that of a name which begins with a digit.
    */
  private def mayRepeat(page: Document, arguments: Vector[Argument]): Boolean =
    val names = HashSet[String](arguments.size)
    lazy val hasNumbers = arguments.exists(_.name.isEmpty)
    arguments.exists:
      case Argument(Some(part), _) if isText(part) =>
        val name = Blanks.trimmed(page.kept(part))
        !names.add(name) || (name.nonEmpty && name.head.isDigit && hasNumbers)
      case _ => false

  /** The arguments whose names can be told, by these names; one without a name has its number. */
  private def byName(page: Document, arguments: Vector[Argument]): Map[String, Vector[Argument]] =
    val numbers = arguments.iterator.scanLeft(1): (number, argument) =>
      if argument.name.isEmpty then number + 1 else number
    arguments
      .zip(numbers)
      .collect:
        case (argument @ Argument(None, _), number)                  => number.toString -> argument
        case (argument @ Argument(Some(part), _), _) if isText(part) =>
          Blanks.trimmed(page.kept(part)) -> argument
      .groupMap((name, _) => name)((_, argument) => argument)

  private def isText(name: Part): Boolean = name.nodes match
    // Nearly every name.
    case Vector(_: Node.Text) => true
    case _                    => TemplateNames.isText(name)

  /** Whether the template would get the same from each of `all`. */
  private def areSame(page: Document, all: Vector[Argument]): Boolean =
    all.tail.forall(other => valueOf(page, all.head).sameElements(valueOf(page, other)))

  /** What [[TemplateCall.value]] gives. */
  private def valueOf(page: Document, argument: Argument): Iterator[Char] =
    val letters = page.keptLetters(argument.value)
    if argument.name.isEmpty then letters else Blanks.trimmed(letters)

  /** The argument, or the `|` before it when it is empty. */
  private def spanOf(argument: Argument): Span =
    val start = argument.name.getOrElse(argument.value).span.start
    val end = argument.value.span.end
    Span(if start == end then start - 1 else start, end)
