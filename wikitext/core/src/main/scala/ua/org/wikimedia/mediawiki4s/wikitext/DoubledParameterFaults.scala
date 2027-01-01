package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.HashSet

/** Finds the parameters that a template is given more than once. A function may get one name for
  * several values, as `{{#switch:}}` does, and what a name with a call in it is only the wiki
  * knows.
  */
private[wikitext] object DoubledParameterFaults:

  def in(page: Document): Vector[Fault] =
    for
      call <- page.templates
      if call.plain.arguments.sizeIs > 1 && mayRepeat(
        page,
        call.plain.arguments
      ) && call.repeatsName && call.title.nonEmpty
      positions <- positionsByName(call)
      fault <- faultOf(page, call, positions)
    yield fault

  /** Whether two names may be the same: told fast, since few calls repeat one. The number of an
    * argument without a name may be that of a name which begins with a digit.
    */
  private def mayRepeat(page: Document, arguments: Vector[Argument]): Boolean =
    val names = HashSet[String](arguments.size)
    val hasNumbers = arguments.exists(_.name.isEmpty)
    arguments.exists:
      case Argument(Some(part), _) =>
        val name = Blanks.trimmed(page.kept(part))
        !names.add(name) || (hasNumbers && name.headOption.exists(_.isDigit))
      case _ => false

  private def positionsByName(call: TemplateCall): Vector[Vector[Int]] =
    call.parameters.map(_.name).distinct.map(call.positionsOf)

  private def faultOf(page: Document, call: TemplateCall, positions: Vector[Int]): Option[Fault] =
    for
      last <- positions.lastOption
      parameter = call.parameters(last)
      if positions.size > 1 && parameter.argument.name.forall(TemplateNames.isText)
    yield
      val earlier = positions.init
      Fault(
        FaultKind.DoubledParameter(parameter.name, areSame(page, call, positions)),
        spanOf(parameter.argument),
        earlier.map(n => spanOf(call.parameters(n).argument))
      )

  /** Calls stand in one another, and whole values are only compared when they begin alike. */
  private def areSame(page: Document, call: TemplateCall, positions: Vector[Int]): Boolean =
    def isOne(values: Iterator[String]): Boolean =
      values.nextOption().forall(first => values.forall(_ == first))
    isOne(positions.iterator.map(n => page.beginning(call.parameters(n).argument.value))) &&
    isOne(positions.iterator.map(call.valueAt))

  private def spanOf(argument: Argument): Span =
    Span(argument.name.getOrElse(argument.value).span.start, argument.value.span.end)
