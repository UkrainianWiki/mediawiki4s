package ua.org.wikimedia.mediawiki4s.wikitext.html.math

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.CharacterReferences
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{SignLink, Unsupported}

/** The formula `html` as MediaWiki writes it when it has looked for links of its signs: it reads
  * the formula as a document in XML and writes that anew, also when no sign has a link
  * (`MathNativeMML::addLinksToMathML`).
  */
final private[math] class LinkedFormula(html: String):
  import LinkedFormula.*

  private val parts: Vector[Part] = Parts.findAllMatchIn(html).map(partOf).toVector

  /** The texts of the elements that may have a link. */
  def signs: Set[String] =
    parts.collect { case Part.Whole(name, _, text) if Linkable(name) => text }.toSet

  /** The formula with `links`, which leads to an [[Unsupported]] when it has more than `most`
    * characters.
    */
  def written(links: Map[String, SignLink], most: Long): String =
    val out = StringBuilder("<?xml version=\"1.0\"?>\n")
    parts.foreach: part =>
      part match
        case Part.Text(text)                => out ++= escaped(text)
        case Part.Start(name, inside)       => out ++= s"<$name$inside>"
        case Part.End(name)                 => out ++= s"</$name>"
        case Part.Whole(name, inside, "")   => out ++= s"<$name$inside/>"
        case Part.Whole(name, inside, text) =>
          val element = s"<$name$inside>${escaped(text)}</$name>"
          out ++= links.get(text).filter(_ => Linkable(name)).fold(element)(linked(element, _))
      if out.length > most then throw Unsupported.TooLong
    out.append('\n').toString

  private def linked(element: String, link: SignLink): String =
    s"<mrow${attribute("href", link.address)}${attribute("title", link.title)}>$element</mrow>"

private object LinkedFormula:

  /** What the formula is made of; `inside` has the attributes, as they are written. */
  private enum Part:
    case Text(text: String)
    case Start(name: String, inside: String)
    case End(name: String)

    /** An element with nothing but `text` in it. */
    case Whole(name: String, inside: String, text: String)

  private val Linkable = Set("mi", "mo", "mtext")

  /** The namespace is written before all attributes. */
  private val Namespace = "xmlns"

  private val Parts = {
    val inside = """(?:\s++[^\s=>/]++="[^"]*+")*+"""
    s"""(?<text>[^<]++)|</(?<end>\\w++)>|<(?<empty>\\w++)(?<ofEmpty>$inside)\\s*+/>|""" +
      s"""<(?<whole>\\w++)(?<ofWhole>$inside)>(?<within>[^<]*+)</\\k<whole>>|""" +
      s"""<(?<start>\\w++)(?<ofStart>$inside)>"""
  }.r

  private val Attribute = """\s(?<name>[^\s=]++)="(?<value>[^"]*+)"""".r

  private def partOf(found: Regex.Match): Part =
    def group(name: String) = Option(found.group(name))
    def inside(name: String) = attributes(found.group(name))
    group("text")
      .map(text => Part.Text(CharacterReferences.decoded(text)))
      .orElse(group("end").map(Part.End(_)))
      .orElse(group("empty").map(Part.Whole(_, inside("ofEmpty"), "")))
      .orElse(group("whole").map: name =>
        Part.Whole(name, inside("ofWhole"), CharacterReferences.decoded(found.group("within"))))
      .getOrElse(Part.Start(found.group("start"), inside("ofStart")))

  private def attributes(written: String): String =
    val all = Attribute
      .findAllMatchIn(written)
      .map(one => one.group("name") -> CharacterReferences.decoded(one.group("value")))
      .toVector
    val (namespace, others) = all.partition((name, _) => name == Namespace)
    (namespace ++ others).map(attribute).mkString

  private def attribute(name: String, value: String): String =
    val text = escaped(value).replace("\"", "&quot;").replace("\n", "&#10;").replace("\t", "&#9;")
    s" $name=\"$text\""

  /** `text` as it stands in a document that names no encoding: in the characters of ASCII. */
  private def escaped(text: String): String =
    val out = StringBuilder()
    text
      .codePoints()
      .forEach:
        case '&'                        => out ++= "&amp;": Unit
        case '<'                        => out ++= "&lt;": Unit
        case '>'                        => out ++= "&gt;": Unit
        case '\r'                       => out ++= "&#13;": Unit
        case char if char > LastOfAscii => out ++= f"&#x$char%X;": Unit
        case char                       => out += char.toChar: Unit
    out.toString

  private val LastOfAscii = 0x7f
