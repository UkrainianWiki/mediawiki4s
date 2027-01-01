package ua.org.wikimedia.mediawiki4s.wikitext

import ArgumentEdit.*

/** Sets the parameter `name` of `call` to `value`, as [[TemplateCall.set]] tells.
  *
  * What follows a `|` of a call reads the same whatever stands around it, but for the few things
  * that [[Surroundings]] knows. So a new argument is read alone, in a call of its own, and refused
  * when that does not give the name and the value.
  *
  * The change of an argument that is there begins with its `|`: then any two changes of one
  * argument overlap, also when its value is empty, and so does a change inside its name.
  */
private[wikitext] final class ArgumentEdit(
    page: Document,
    call: TemplateCall,
    name: String,
    value: String,
    swallowed: Swallowed
) extends ArgumentChange(page, call, name, swallowed, "set"):

  protected def changes: Vector[Edit.Change] =
    checkCall()
    call.position(name) match
      case Some(n) if call.valueAt(n) == value =>
        Vector(unchanged(call.parameters(n).argument))
      case Some(n) =>
        checkMarks(value)
        if call.isCut then checkPlain()
        changesOf(n)
      case None =>
        checkMarks(s"$name=$value")
        if call.isCut then refuse(EditRefusal.Page, "the call has a mark such as <noinclude> in it")
        Vector(added)

  // A parameter that is there

  private def changesOf(n: Int): Vector[Edit.Change] =
    val old = call.parameters(n).argument
    old.name match
      case Some(written) => Vector(changed(written, old.value))
      case None          => changedWithoutName(n, old.value)

  /** Writes the value that is there once more, so that no other edit can change it. */
  private def unchanged(old: Argument): Edit.Change =
    val span = whole(old)
    Edit.Change(span, page.text(span))

  /** Changes a value that has a name, `written` so. */
  private def changed(written: Part, old: Part): Edit.Change =
    val place = placeInNamed(old)
    val asWritten = page.text(written.span)
    checkNamed(s"$asWritten=${around(old, place)}", value, old.span.start)
    checkLoss(place)
    Edit.Change(Span(written.span.start - 1, place.end), s"|$asWritten=${before(old, place)}$value")

  /** Changes a value without a name. One that needs a name, since it has a `=`, gets its number,
    * and so do those without a name after it, which would count from 1 again.
    */
  private def changedWithoutName(n: Int, old: Part): Vector[Edit.Change] =
    val place = placeInUnnamed(old)
    val written = around(old, place)
    val span = Span(old.span.start - 1, place.end)
    checkLoss(place)
    if readsAs(written, None, value) then
      checkSurroundings(written, value, old.span.start)
      Vector(Edit.Change(span, s"|${before(old, place)}$value"))
    else
      if call.isCut then
        refuse(
          EditRefusal.Page,
          "it needs a name, and the call has a mark such as <noinclude> in it"
        )
      checkNamed(s"$name=$written", value, old.span.start)
      Edit.Change(span, s"|$name=${before(old, place)}$value") +: namesAfter(n)

  /** Writes the numbers of the parameters without a name after the one at `n`. */
  private def namesAfter(n: Int): Vector[Edit.Change] =
    (n + 1 until call.parameters.size).toVector
      .filter(call.parameters(_).argument.name.isEmpty)
      .map(numbered)

  /** The source of `old` with the new value at `place`. */
  private def around(old: Part, place: Span): String =
    s"${before(old, place)}$value${page.text(Span(place.end, old.span.end))}"

  private def before(old: Part, place: Span): String =
    page.text(Span(old.span.start, place.start))

  /** The place of a named value: without the blanks and comments at its ends. That of an empty one
    * is before its first comment and the end of its line.
    */
  private def placeInNamed(old: Part): Span =
    placeOf(old, withoutBlanks).getOrElse:
      val at = old.span.start + Blanks.beforeLineEnd(page.text(old.span)).length
      Span(at, at)

  /** The place of a value without a name, whose blanks count: without the comments at its ends. */
  private def placeInUnnamed(old: Part): Span =
    placeOf(old, Some(_)).getOrElse(Span(old.span.start, old.span.start))

  /** From the first to the last of what counts in `old`, its texts as `ofText` leaves them. */
  private def placeOf(old: Part, ofText: Span => Option[Span]): Option[Span] =
    val counted = old.nodes.flatMap:
      case Node.Text(span)                  => ofText(span)
      case _: (Node.Comment | Node.Ignored) => None
      case node                             => Some(node.span)
    for
      first <- counted.headOption
      last <- counted.lastOption
    yield Span(first.start, last.end)

  private def withoutBlanks(span: Span): Option[Span] =
    val text = page.text(span)
    val start = span.start + Blanks.leading(text).length
    Option.when(start < span.end)(Span(start, span.end - Blanks.trailing(text).length))

  // A parameter that is not there

  private def added: Edit.Change =
    val at = call.plain.span.end - "}}".length
    val layout = call.lastNamed.fold(ArgumentLayout.Plain)(ArgumentLayout.of(page, _))
    val written = layout.argument(name, value)
    checkNamed(written, s"$name=$value", at)
    if page.surroundings.mayTakePipeAsText then refuse(EditRefusal.Page, Surroundings.TooManyOpen)
    Edit.Change(Span(at, at), s"${lineBefore(layout)}|$written")

  /** What has to stand before the `|` of a new parameter so that it begins a line as the last one
    * does. A last parameter without a name keeps its blanks, so nothing is put after it.
    */
  private def lineBefore(layout: ArgumentLayout): String =
    call.parameters.lastOption.map(_.argument) match
      case Some(Argument(Some(written), old)) =>
        val line = layout.lineBefore
        if line.nonEmpty then checkLast(Span(written.span.start, old.span.end))
        line
      case _ => ""

  /** Blanks after a named value are not in it, but they end the name of a tag that is open. */
  private def checkLast(last: Span): Unit =
    if page.surroundings.hasOpenTag(last) then
      refuse(EditRefusal.Page, "the last parameter of the call would read differently")

  // Checks

  /** A mark in a value could hide the rest of the page from those that transclude it. */
  private def checkMarks(text: String): Unit =
    if Surroundings.mayBeMark(text) then
      refuse(EditRefusal.Value, "a mark such as <noinclude> is in it")

  /** Where the page is transcluded, a call with a mark in it may be read otherwise, so that a value
    * with any markup could be a part of what stands around it.
    */
  private def checkPlain(): Unit =
    if value.exists(Markup.contains(_)) then
      refuse(
        EditRefusal.Page,
        "the call has a mark such as <noinclude> in it, and the value has markup"
      )

  /** `added` is what the page does not have yet of the `argument`. */
  private def checkNamed(argument: String, added: String, at: Int): Unit =
    if !readsAs(argument, Some(name), value) then
      refuse(EditRefusal.Value, "the name or the value would not be read back as given")
    checkSurroundings(argument, added, at)

  private def checkSurroundings(argument: String, added: String, at: Int): Unit =
    page.surroundings.conflict(argument, added, at).foreach(refuse)

private object ArgumentEdit:

  private val Markup = "[]{}|=<>\n"
