package ua.org.wikimedia.mediawiki4s.wikitext.math

import MathMl.{element, leaf, mo}

/** Texts in a formula, spaces and signs of a size. */
private[math] object Boxes:

  /** `Box::toMMLTree`: the text of `\text{…}`, whose outer spaces stay. */
  def words(text: String): MathMl =
    val end = if text.endsWith(" ") then text.reverse.dropWhile(_ == ' ').reverse + Space else text
    val whole = if end.startsWith(" ") then Space + end.dropWhile(_ == ' ') else end
    element("mrow", TexClass.Ord)(leaf("mtext", whole))

  private val Space = "&#xA0;"

  def space(width: String): MathMl = leaf("mspace", "", attributes = Attributes("width" -> width))

  /** `BaseParsing::makeBig` */
  def big(big: Tex.Big): MathMl =
    val (texClass, size) = Commands.of(big.command).flatMap(_.writing) match
      case Some(Writing.MakeBig(texClass, size)) => (texClass, size)
      case _                                     => ("", "")
    val sign = big.delimiter.trim
    val sized = Attributes("maxsize" -> size, "minsize" -> size)
    val stretched =
      if Stretched.contains(sign) then
        sized ++ Attributes("stretchy" -> "true", "symmetric" -> "true")
      else sized
    val side = big.command.last match
      case 'l' => Attributes(MathMl.ClassTag -> TexClass.Open)
      case 'r' => Attributes(MathMl.ClassTag -> TexClass.Close)
      case _   => Attributes.Empty
    val attributes = stretched ++ side
    Literals
      .delimiter(sign, attributes, takesOwn = false)
      .getOrElse:
        element("mrow", TexClass.Ord)(
          element("mrow", texClass)(mo(big.delimiter, attributes = attributes))
        )

  private val Stretched = Set(
    "\\|",
    "\\vert",
    "|",
    "\\uparrow",
    "\\downarrow",
    "\\Uparrow",
    "\\Downarrow",
    "\\updownarrow",
    "/",
    "\\backslash",
    "\\Updownarrow"
  )
