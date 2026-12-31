package ua.org.wikimedia.mediawiki4s.wikitext.math

import java.util.regex.Pattern

/** The attributes of an element, in the order in which they were first set. */
private[math] final case class Attributes(all: Vector[(String, String)]):

  def get(name: String): Option[String] =
    all.collectFirst { case (`name`, value) => value }

  /** With `value` for `name`, in the place where it was. */
  def updated(name: String, value: String): Attributes =
    if get(name).isEmpty then Attributes(all :+ (name -> value))
    else
      Attributes(all.map:
        case (`name`, _) => name -> value
        case other       => other)

  def removed(name: String): Attributes = Attributes(all.filter((key, _) => key != name))

  def ++(others: Attributes): Attributes =
    others.all.foldLeft(this) { case (done, (name, value)) => done.updated(name, value) }

private[math] object Attributes:
  val Empty: Attributes = Attributes(Vector.empty)

  def apply(all: (String, String)*): Attributes = Attributes(all.toVector)

/** MathML as it is being made: what the classes `MMLbase` and its kin are in the extension Math. */
private[math] enum MathMl:

  /** Elements side by side, without one around them (`MMLarray`). */
  case Row(children: Vector[MathMl])
  case Element(name: String, attributes: Attributes, children: Vector[MathMl])

  /** An element with a text and no children (`MMLleaf`). The text may have a character written by
    * its number, as `&#x338;`; all else in it is written with escapes.
    */
  case Leaf(name: String, attributes: Attributes, text: String)

  /** Whether the extension takes it for nothing: also an element without children, but no leaf. */
  def isEmpty: Boolean =
    this match
      case Row(children)           => children.forall(_.isEmpty)
      case Element("mtable", _, _) => false
      case Element(_, _, children) => children.isEmpty
      case Leaf(_, _, _)           => false

  /** All text in it. */
  def content: String =
    val out = StringBuilder()
    def add(part: MathMl): Unit =
      part match
        case Row(children)           => children.foreach(add)
        case Element(_, _, children) => children.foreach(add)
        case Leaf(_, _, text)        => out.append(text): Unit
    add(this)
    out.toString

  def isOperator: Boolean =
    this match
      case Leaf("mo", _, _) => true
      case _                => false

  /** With an attribute, if it is an element. */
  def having(name: String, value: String): MathMl =
    this match
      case Row(_)                             => this
      case Element(tag, attributes, children) =>
        Element(tag, attributes.updated(name, value), children)
      case Leaf(tag, attributes, text) => Leaf(tag, attributes.updated(name, value), text)

  /** The HTML, `None` when it has more than `most` characters: it is not written further then. */
  def html(most: Int): Option[String] =
    val out = StringBuilder()
    Option.when(MathMl.write(this, out, most))(out.toString)

private[math] object MathMl:

  val Nothing: MathMl = Row(Vector.empty)

  def row(children: MathMl*): MathMl = Row(children.toVector)

  /** The attribute with the class of TeX, which the extension writes for MathJax. */
  val ClassTag: String = "data-mjx-texclass"

  /** An element with its class of TeX, which stands after the other attributes; none for "". */
  def element(
      name: String,
      texClass: String = "",
      attributes: Attributes = Attributes.Empty
  )(children: MathMl*): MathMl =
    Element(name, classed(attributes, texClass), children.toVector)

  def leaf(
      name: String,
      text: String,
      texClass: String = "",
      attributes: Attributes = Attributes.Empty
  ): MathMl = Leaf(name, classed(attributes, texClass), text)

  private def classed(attributes: Attributes, texClass: String): Attributes =
    if texClass.isEmpty then attributes else attributes.updated(ClassTag, texClass)

  /** An operator. Its limits stay where TeX puts them (`MMLmo`). */
  def mo(
      text: String,
      texClass: String = "",
      attributes: Attributes = Attributes.Empty
  ): MathMl =
    val fixed =
      if attributes.get(MovableLimits).isEmpty && WithMovableLimits.contains(text.trim) then
        Attributes(MovableLimits -> "false") ++ attributes
      else attributes
    leaf("mo", text, texClass, fixed)

  private val MovableLimits = "movablelimits"

  /** `MMLmo::MOVABLE_LIMITS`. */
  private val WithMovableLimits: Set[String] =
    Set(
      "∏",
      "∐",
      "∑",
      "⋀",
      "⋁",
      "⋂",
      "⋃",
      "⨀",
      "⨁",
      "⨂",
      "⨃",
      "⨄",
      "⨅",
      "⨆",
      "⨇",
      "⨈",
      "⨉",
      "⨊",
      "⨝",
      "⨞",
      "⫼",
      "⫿"
    )

  /** The one place where the text of a formula becomes HTML. It ends, with `false`, once `out` has
    * more than `most` characters: attributes, as a colour, stand again on every element.
    */
  private def write(node: MathMl, out: StringBuilder, most: Int): Boolean =
    node match
      case Row(children)                       => children.forall(write(_, out, most))
      case Element(name, attributes, children) =>
        open(name, attributes, out)
        val isWhole = out.length <= most && children.forall(write(_, out, most))
        close(name, out)
        isWhole && out.length <= most
      case Leaf(name, attributes, text) =>
        open(name, attributes, out)
        out.append(escaped(text))
        close(name, out)
        out.length <= most

  private def open(name: String, attributes: Attributes, out: StringBuilder): Unit =
    out.append('<').append(name): Unit
    attributes.all.foreach: (key, value) =>
      out.append(' ').append(key).append("=\"").append(escaped(value)).append('"')
    out.append('>'): Unit

  private def close(name: String, out: StringBuilder): Unit =
    out.append("</").append(name).append('>'): Unit

  /** A text or a value as HTML, but for a character written by its number, which stays. */
  private def escaped(text: String): String =
    if text.forall(char => !Escapes.contains(char)) then text
    else
      ByNumber
        .matcher(text.flatMap(char => Escapes.getOrElse(char, char.toString)))
        .replaceAll("&#$1;")

  private val Escapes = Map('&' -> "&amp;", '<' -> "&lt;", '>' -> "&gt;", '"' -> "&quot;")
  private val ByNumber = Pattern.compile("&amp;#(x[0-9A-Fa-f]+|[0-9]+);")
