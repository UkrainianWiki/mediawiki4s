package ua.org.wikimedia.mediawiki4s.wikitext

import ArgumentLayout.*

/** How a named argument is laid out: the blanks before its name, the `width` of the name with the
  * blanks `afterName`, the blanks after its `=` and those at its end. `lineBefore` is what the next
  * argument needs before its `|` to stand on a line as this one does.
  */
private[wikitext] final case class ArgumentLayout(
    beforeName: String,
    width: Int,
    afterName: String,
    afterEquals: String,
    atEnd: String,
    lineBefore: String
):

  /** What follows the `|` of an argument laid out as this one. */
  def argument(name: String, value: String): String =
    s"$beforeName$name${blanksAfter(name)}=$afterEquals$value$atEnd"

  /** Spaces up to the column of the `=`, at least one. Without blanks, or with others than spaces,
    * there is no column to keep.
    */
  private def blanksAfter(name: String): String =
    if afterName.isEmpty || afterName.exists(_ != ' ') then afterName
    else " " * math.max(1, width - lengthOf(name))

private[wikitext] object ArgumentLayout:

  /** `name=value` and nothing else. */
  val Plain: ArgumentLayout = ArgumentLayout("", 0, "", "", "", "")

  /** The layout of `argument`, one with a name. */
  def of(page: Document, argument: NamedArgument): ArgumentLayout =
    val name = page.text(argument.name.span)
    val value = page.text(argument.value.span)
    val beforeName = Blanks.leading(name)
    val isBlank = Blanks.leading(value).length == value.length
    val afterEquals = if isBlank then Blanks.beforeLineEnd(value) else Blanks.leading(value)
    val atEnd = if isBlank then value.substring(afterEquals.length) else Blanks.trailing(value)
    ArgumentLayout(
      beforeName,
      lengthOf(name) - lengthOf(beforeName),
      Blanks.trailing(name.substring(beforeName.length)),
      afterEquals,
      atEnd,
      lineBefore(Blanks.before(page.source, argument.name.span.start - 1), atEnd)
    )

  /** The line's end and the indentation in `beforeBar`, the blanks before the `|` of an argument,
    * as far as they are not at its end already.
    */
  private def lineBefore(beforeBar: String, atEnd: String): String =
    val line = beforeBar.lastIndexOf('\n')
    if line < 0 then ""
    else if !atEnd.contains('\n') then beforeBar.substring(line)
    else if atEnd.endsWith("\n") then beforeBar.substring(line + 1)
    else ""

  /** The length as a reader counts it, with an emoji as one. */
  private def lengthOf(text: String): Int = text.codePointCount(0, text.length)

/** An argument that has a name. */
private[wikitext] final case class NamedArgument(name: Part, value: Part)
