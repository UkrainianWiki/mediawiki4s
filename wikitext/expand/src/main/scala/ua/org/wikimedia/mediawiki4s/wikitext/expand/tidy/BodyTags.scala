package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import BodyTags.*

/** The tags of a page outside its tables and in their cells (the mode "in body" of HTML 5). Those
  * that no page can have, `<form>` and its like, are read as unknown ones.
  */
final private[tidy] class BodyTags(builder: TreeBuilder):

  import builder.{formatting, open}

  def start(tag: Tag, attributes: Vector[Attribute]): Unit =
    val name = tag.name
    if Metadata(name) then builder.insertVoid(tag, attributes)
    else if Blocks(name) || name == "pre" || name == "table" then block(tag, attributes)
    else if Headings(name) then
      builder.closeParagraph()
      if Headings(open.top.tag.name) then builder.pop()
      builder.insert(tag, attributes): Unit
    else if tag.isItem then
      val closed = if name == "li" then Vector("li") else Vector("dd", "dt")
      closed.find(open.isInItems).foreach(builder.close)
      block(tag, attributes)
    else if name == "a" then link(tag, attributes)
    else if tag.isSplit then format(tag, attributes)
    else if name == "hr" then
      builder.closeParagraph()
      builder.insertVoid(tag, attributes)
    else if tag.isVoid then
      if !SourcesOfMedia(name) then builder.reconstruct()
      builder.insertVoid(tag, attributes)
    else if RubyParts.contains(name) then
      if open.isInScope("ruby") then builder.closeImplied(RubyParts(name))
      builder.insert(tag, attributes): Unit
    else if !Ignored(name) then
      builder.reconstruct()
      builder.insert(tag, attributes): Unit

  private def block(tag: Tag, attributes: Vector[Attribute]): Unit =
    builder.closeParagraph()
    builder.insert(tag, attributes): Unit

  private def format(tag: Tag, attributes: Vector[Attribute]): Unit =
    builder.reconstruct()
    formatting.push(builder.insert(tag, attributes))

  private def link(tag: Tag, attributes: Vector[Attribute]): Unit =
    for element <- formatting.named(tag.name) do
      builder.closeFormatting(tag.name)
      formatting.remove(element)
      open.remove(element)
    format(tag, attributes)

  def end(name: String): Unit = name match
    case "p" =>
      if !open.isInScope(name) then builder.insert(Tag(name), Vector.empty): Unit
      builder.close(name)
    case "li"                => closeIf(open.isInList(name), name)
    case "pre" | "dd" | "dt" => closeIf(open.isInScope(name), name)
    case _ if Blocks(name)   => closeIf(open.isInScope(name), name)
    case _ if Headings(name) && Headings.exists(open.isInScope) =>
      builder.closeImplied()
      builder.popThrough(element => Headings(element.tag.name))
    case _ if Headings(name)    => ()
    case "br"                   => start(Tag(name), Vector.empty)
    case _ if Tag(name).isSplit => builder.closeFormatting(name)
    case "html" | "body"        => ()
    case _                      => builder.closeOther(name)

  private def closeIf(isOpen: Boolean, name: String): Unit = if isOpen then builder.close(name)

private[tidy] object BodyTags:

  private val Blocks =
    Set("address", "article", "aside", "blockquote", "center", "details", "dir") ++
      Set("div", "dl", "fieldset", "figcaption", "figure", "footer", "header", "main", "menu") ++
      Set("nav", "ol", "section", "summary", "ul", "p")
  val Headings: Set[String] = Set("h1", "h2", "h3", "h4", "h5", "h6")
  private val Metadata = Set("link", "meta")
  private val SourcesOfMedia = Set("source", "track")

  /** Each with the one that its beginning does not close. */
  private val RubyParts = Map("rb" -> "", "rtc" -> "", "rp" -> "rtc", "rt" -> "rtc")
  private val Ignored = Set("html", "head", "body", "caption", "col", "colgroup", "frame") ++
    Set("tbody", "td", "tfoot", "th", "thead", "tr")
