package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

import org.w3c.dom.Element
import org.xml.sax.InputSource

/** The bot's markup read back as XML: a page (it starts with its doctype) or a fragment, which is
  * read under an element of its own.
  */
final class Markup private (val root: Element):

  /** The element with this `id` attribute. */
  def byId(id: String): Option[Element] =
    val all = root.getElementsByTagName("*")
    (root +: Vector.tabulate(all.getLength)(all.item).collect { case element: Element => element })
      .find(_.getAttribute("id") == id)

object Markup:

  def parse(markup: String): Markup =
    val whole = if markup.startsWith("<!DOCTYPE") then markup else s"<fragment>$markup</fragment>"
    val builder = DocumentBuilderFactory.newInstance.newDocumentBuilder()
    new Markup(builder.parse(InputSource(StringReader(whole))).getDocumentElement)
