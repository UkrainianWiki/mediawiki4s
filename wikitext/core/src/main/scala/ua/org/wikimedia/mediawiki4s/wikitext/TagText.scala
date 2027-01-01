package ua.org.wikimedia.mediawiki4s.wikitext

import scala.collection.immutable.VectorMap

/** What stands in a tag behind its name, as MediaWiki has it when it reads the attributes: comments
  * are gone, and what `<nowiki>` holds stands there itself, so a quote or a blank in it counts. Its
  * `<` and `>` are codes, as MediaWiki has them, and end nothing. `others` are the nodes that a
  * character of `text` stands for, such as a call, by the places of these.
  */
private[wikitext] final class TagText(source: String, text: String, others: VectorMap[Int, Node]):

  /** The attributes by their names, in the order of the tag. Of `others` each is in a value as it
    * is written, and the text that it may give is none of the names.
    */
  def attributes: Map[String, String] = VectorMap.from(TagAttributes.read(text)(valueIn))

  private def valueIn(from: Int, until: Int): String =
    val written = text.substring(from, until)
    val held = if others.isEmpty then Vector.empty else (from until until).filter(others.contains)
    if held.isEmpty then TagAttributes.valueOf(written)
    else
      val start = from + written.indexWhere(!Blanks.isBlank(_))
      val end = from + written.lastIndexWhere(!Blanks.isBlank(_)) + 1
      (start +: held.map(_ + 1))
        .zip(held :+ end)
        .map((first, last) => TagAttributes.withSingleBlanks(text.substring(first, last)))
        .map(CharacterReferences.decoded)
        .zipAll(held.map(others(_).span.in(source)), "", "")
        .map(_ + _)
        .mkString

private[wikitext] object TagText:

  /** The text of `siblings`, which are of `source`, from `from` until `until`. */
  def of(source: String, siblings: Siblings, from: Int, until: Int): TagText =
    val marks = (from until until).filter: at =>
      Siblings.standsForOther(siblings.text.charAt(at)) &&
        !siblings.nodeAt(at).isInstanceOf[Node.Text]
    val text = StringBuilder()
    val others = VectorMap.newBuilder[Int, Node]
    for (at, before) <- marks.zip(from +: marks.map(_ + 1)) do
      text ++= siblings.text.substring(before, at)
      siblings.nodeAt(at) match
        case Node.Extension(_, "nowiki", content, _) =>
          text ++= Siblings
            .readFrom(content.fold("")(_.in(source)))
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        case other =>
          others += text.length -> other
          text += Siblings.Marker
    text ++= siblings.text.substring(marks.lastOption.fold(from)(_ + 1), until)
    TagText(source, text.toString, others.result())
