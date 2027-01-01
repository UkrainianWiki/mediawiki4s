package ua.org.wikimedia.mediawiki4s.wikitext

/** What setting and removing the parameter `name` of `call` have in common; `done` is the word for
  * it in a refusal.
  */
private[wikitext] abstract class ArgumentChange(
    page: Document,
    call: TemplateCall,
    name: String,
    swallowed: Swallowed,
    done: String
):

  /** The change, for [[Document.edited]] of `page`. */
  final def edit: Edit = Edit(page.mark, changes)

  protected def changes: Vector[Edit.Change]

  protected def refuse(reason: EditRefusal, why: String): Nothing =
    throw EditRefusedException(reason, s"""parameter "$name" cannot be $done: $why""")

  protected def checkCall(): Unit =
    if call.isFunction then
      refuse(EditRefusal.NotATemplate, "the call is of a function, not of a template")
    else if !call.isCallable then
      refuse(EditRefusal.NotATemplate, "the call has a name that no page can have")

  /** Checks that the source in `old` may be taken away. */
  protected def checkLoss(old: Span): Unit =
    page.surroundings.loss(old).foreach(refuse(EditRefusal.Page, _))
    if swallowed == Swallowed.Refuse && call.title.exists(page.surroundings.holdsCallOf(_, old))
    then
      refuse(
        EditRefusal.OtherCalls,
        "other calls of the same template stand in what it would take away"
      )

  /** All that an argument is made of, from its `|` on. */
  protected def whole(argument: Argument): Span =
    Span(argument.name.getOrElse(argument.value).span.start - 1, argument.value.span.end)

  /** Writes the number of the parameter without a name at `n`, which would have another one. */
  protected def numbered(n: Int): Edit.Change =
    val number = call.parameters(n).name
    val old = call.parameters(n).argument.value
    if hasBlanksAtEnds(old) || !mayEndAfter(old) then
      refuse(
        EditRefusal.Page,
        "one without a name after it needs a name, by which it would lose its blanks"
      )
    Edit.Change(Span(old.span.start - 1, old.span.start), s"|$number=")

  /** Whether a value begins or ends with a blank, comments aside. */
  private def hasBlanksAtEnds(value: Part): Boolean =
    val kept = value.nodes.filter:
      case _: (Node.Comment | Node.Ignored) => false
      case _                                => true
    kept.headOption.exists(isBlankAt(_, _.start)) || kept.lastOption.exists(isBlankAt(_, _.end - 1))

  private def isBlankAt(node: Node, place: Span => Int): Boolean = node match
    case Node.Text(span) => Blanks.isBlank(page.source.charAt(place(span)))
    case _               => false

  /** Whether `part` of the call reads the same with the `}}` of the call right after it. A row of
    * `}` is read as a whole, so the `}}` can only change what ends with a `}`: a text gives its `}`
    * to the end of the call, and a call with a `{` before it, `{{{a}}`, becomes a parameter. A
    * parameter takes three at most, and in anything deeper the row was long enough before. So
    * nothing that is in `part` is read again, however deep it is.
    */
  protected def mayEndAfter(part: Part): Boolean = part.nodes.lastOption.forall:
    case Node.Text(span)           => page.source.charAt(span.end - 1) != '}'
    case Node.Template(span, _, _) => page.source.charAt(span.start - 1) != '{'
    case _                         => true

  /** Whether `argument`, what follows a `|`, is one argument with this name and value. */
  protected def readsAs(argument: String, name: Option[String], value: String): Boolean =
    val alone = Wikitext.parse(s"{{t|$argument}}", page.syntax)
    alone.nodesWithoutLinks match
      case Vector(node @ Node.Template(_, _, Vector(read))) =>
        val call = TemplateCall(alone, node)
        read.name.isDefined == name.isDefined && name.forall(call.position(_).isDefined) &&
        call.valueAt(0) == value
      case _ => false
