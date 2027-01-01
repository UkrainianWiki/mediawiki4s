package ua.org.wikimedia.mediawiki4s.wikitext.html.highlight

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, HtmlAttributes}

/** The element around a code: `own` are the attributes that its tag gives it, `lexer` its language.
  */
final private[html] case class CodeFrame(
    own: Vector[Attribute],
    lexer: Option[String],
    isRightToLeft: Boolean,
    hasLines: Boolean,
    hasCopy: Boolean
):
  import CodeFrame.*

  /** `inside` in an element of its own. */
  def block(inside: String): String = around("div", inside)

  /** `inside` in a line of text. */
  def inLine(inside: String): String = around("code", inside)

  private def around(element: String, inside: String): String =
    s"<$element${HtmlAttributes.written(attributes)}>$inside</$element>"

  /** The classes stand where the tag has its own. */
  private def attributes: Vector[Attribute] =
    val direction = if isRightToLeft then "rtl" else "ltr"
    val classes = Vector(Name) ++
      lexer.map(name => s"$Name-lang-$name") ++
      Vector(s"mw-content-$direction") ++
      Option.when(hasLines)(s"$Name-lines") ++
      Option.when(hasCopy)(s"$Name-copy")
    val all = classes.mkString(" ")
    val framed =
      if own.exists(_.name == Class) then
        own.map(one => if one.name == Class then one.copy(value = s"${one.value} $all") else one)
      else own :+ Attribute(Class, all)
    framed :+ Attribute("dir", direction)

private[html] object CodeFrame:

  private val Class = "class"
  private val Name = "mw-highlight"
