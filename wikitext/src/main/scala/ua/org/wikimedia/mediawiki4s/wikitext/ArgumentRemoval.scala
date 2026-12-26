package ua.org.wikimedia.mediawiki4s.wikitext

/** Removes the parameter `name` of `call`, as [[TemplateCall.remove]] tells: each of its arguments
  * from its `|` to the next one or to the end of the call.
  *
  * When nothing follows, the `}}` comes to stand where the `|` was. What is before it has to read
  * the same then, which is checked for every argument: another edit may take away all that follows.
  */
private[wikitext] final class ArgumentRemoval(page: Document, call: TemplateCall, name: String)
    extends ArgumentChange(page, call, name, "removed"):

  def edit: Edit =
    checkCall()
    val removed = call.positionsOf(name)
    if removed.nonEmpty && call.isCut then refuse("the call has a mark such as <noinclude> in it")
    Edit(removed.map(removal) ++ numbersAfter(removed))

  private def removal(n: Int): Edit.Change =
    val span = whole(call.parameters(n).argument)
    checkLoss(span)
    if !mayEndAt(n) then refuse("what stands before it would read differently without it")
    Edit.Change(span, "")

  /** Those without a name after the first removed one without a name would count one less. */
  private def numbersAfter(removed: Vector[Int]): Vector[Edit.Change] =
    removed
      .find(isUnnamed)
      .fold(Vector.empty): first =>
        (first + 1 until call.parameters.size).toVector
          .filter(n => isUnnamed(n) && call.parameters(n).name != name)
          .map(numbered)

  private def isUnnamed(n: Int): Boolean = call.parameters(n).argument.name.isEmpty

  /** Whether the call may end before the argument at `n`. */
  private def mayEndAt(n: Int): Boolean =
    if n == 0 then isNamedAlone
    else
      val before = call.parameters(n - 1)
      before.name == name || readsAs(
        page.text(whole(before.argument)).drop(1),
        before.argument.name.map(_ => before.name),
        call.valueAt(n - 1)
      )

  /** Whether the call has the same name without arguments, and is not that of a variable then. */
  private def isNamedAlone: Boolean =
    val alone = Wikitext.parse(s"{{${page.text(call.plain.name.span)}}}", page.syntax)
    alone.nodesWithoutLinks match
      case Vector(node @ Node.Template(_, _, Vector())) =>
        val read = TemplateCall(alone, node)
        read.name == call.name && !read.isFunction
      case _ => false
