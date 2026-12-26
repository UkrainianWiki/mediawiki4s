package ua.org.wikimedia.mediawiki4s.wikitext

/** What setting and removing the parameter `name` of `call` have in common; `done` is the word for
  * it in a refusal.
  */
private[wikitext] abstract class ArgumentChange(
    page: Document,
    call: TemplateCall,
    name: String,
    done: String
):

  def edit: Edit

  protected def refuse(why: String): Nothing =
    throw IllegalArgumentException(s"""parameter "$name" cannot be $done: $why""")

  protected def checkCall(): Unit =
    if call.isFunction then refuse("the call is of a function, not of a template")
    else if !call.isCallable then refuse("the call has a name that no page can have")

  protected def checkLoss(old: Span): Unit = page.surroundings.loss(old).foreach(refuse)

  /** All that an argument is made of, from its `|` on. */
  protected def whole(argument: Argument): Span =
    Span(argument.name.getOrElse(argument.value).span.start - 1, argument.value.span.end)

  /** Writes the number of the parameter without a name at `n`, which would have another one. */
  protected def numbered(n: Int): Edit.Change =
    val number = call.parameters(n).name
    val old = call.parameters(n).argument.value.span
    if !readsAs(s"$number=${page.text(old)}", Some(number), call.valueAt(n)) then
      refuse("one without a name after it needs a name, by which it would lose its blanks")
    Edit.Change(Span(old.start - 1, old.start), s"|$number=")

  /** Whether `argument`, what follows a `|`, is one argument with this name and value. */
  protected def readsAs(argument: String, name: Option[String], value: String): Boolean =
    val alone = Wikitext.parse(s"{{t|$argument}}", page.syntax)
    alone.nodesWithoutLinks match
      case Vector(node @ Node.Template(_, _, Vector(read))) =>
        val call = TemplateCall(alone, node)
        read.name.isDefined == name.isDefined && name.forall(call.position(_).isDefined) &&
        call.valueAt(0) == value
      case _ => false
