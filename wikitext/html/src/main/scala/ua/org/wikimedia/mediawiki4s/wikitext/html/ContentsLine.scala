package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Codes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.{Comment, Element, Node, Text, Tidy}
import ua.org.wikimedia.mediawiki4s.wikitext.{Blanks, Escapes}

/** A heading as a contents box has it: `html` with only a few tags, and its `text` alone. */
final private[html] case class ContentsLine(html: String, text: String)

private[html] object ContentsLine:

  /** The line of a heading with `inside` in it (`Parser::cleanUpTocLine`). */
  def of(inside: String): ContentsLine =
    val html = StringBuilder()
    val text = StringBuilder()

    @tailrec def write(steps: List[Step]): Unit = steps match
      case Nil                        => ()
      case Step.End(tag, at) :: after =>
        // What is left of a `<span id="a"></span>` says nothing.
        if tag == "span" && html.length == at then html.setLength(html.lastIndexOf("<"))
        else html ++= s"</$tag>"
        write(after)
      case Step.Of(node: Text) :: after =>
        val read = Escapes.referencesDecoded(Codes.normal(FrenchSpaces.armoured(node.text)))
        text ++= read
        html ++= escaped(read)
        write(after)
      case Step.Of(node: Element) :: after =>
        val inside = node.children.map(Step.Of(_)).toList
        val tag = node.tag.name
        if tag == "style" then write(after)
        else if Kept(tag) then
          html ++= s"<$tag${direction(node)}>"
          write(inside ::: Step.End(tag, html.length) :: after)
        else write(inside ::: after)
      case Step.Of(_: Comment) :: after => write(after)

    // MediaWiki reads the heading once more after its repair.
    val repaired = Tidy.tidied(inside, FrenchSpaces.armoured)
    write(Tidy.tree(repaired).children.map(Step.Of(_)).toList)
    ContentsLine(Blanks.trimmed(html.toString), Blanks.trimmed(text.toString))

  private enum Step:
    case Of(node: Node)
    case End(tag: String, at: Int)

  private val Kept = Set("span", "sup", "sub", "bdi", "i", "b", "s", "strike", "q")

  private def direction(element: Element): String =
    element.attributes
      .find(one => one.name == "dir" && (one.value == "rtl" || one.value == "ltr"))
      .filter(_ => element.tag.name == "span")
      .fold("")(one => s""" dir="${one.value}"""")

  private def escaped(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace("\u0338", "&#x338;")
