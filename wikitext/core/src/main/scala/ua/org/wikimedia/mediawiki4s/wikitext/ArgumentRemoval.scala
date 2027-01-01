package ua.org.wikimedia.mediawiki4s.wikitext

/** Removes the parameter `name` of `call`, as [[TemplateCall.remove]] tells: each of its arguments
  * from its `|` to the next one or to the end of the call.
  *
  * When nothing follows, the `}}` comes to stand where the `|` was. What is before it has to read
  * the same then, which is checked for every argument: another edit may take away all that follows.
  */
private[wikitext] final class ArgumentRemoval(
    page: Document,
    call: TemplateCall,
    name: String,
    swallowed: Swallowed
) extends ArgumentChange(page, call, name, swallowed, "removed"):

  protected def changes: Vector[Edit.Change] =
    checkCall()
    val removed = call.positionsOf(name)
    if removed.nonEmpty && call.isCut then
      refuse(EditRefusal.Page, "the call has a mark such as <noinclude> in it")
    removed.map(removal) ++ numbersAfter(removed)

  private def removal(n: Int): Edit.Change =
    val span = whole(call.parameters(n).argument)
    checkLoss(span)
    if !mayEndAt(n) then
      refuse(EditRefusal.Page, "what stands before it would read differently without it")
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

  /** Whether the call may end before the argument at `n`. A name that is all text may be that of a
    * variable then.
    */
  private def mayEndAt(n: Int): Boolean =
    if n == 0 then
      mayEndAfter(call.plain.name) && !TemplateNames.isVariable(
        page.source,
        call.plain,
        page.syntax
      )
    else
      val before = call.parameters(n - 1)
      before.name == name || mayEndAfter(before.argument.value)
