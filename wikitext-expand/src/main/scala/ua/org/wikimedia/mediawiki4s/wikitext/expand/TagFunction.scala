package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.immutable.VectorMap

import ua.org.wikimedia.mediawiki4s.wikitext.Stretch

import Result.Text

/** `{{#tag:ref|text|name=a}}`, which makes a tag of what is expanded (`tagObj`). */
private[expand] object TagFunction:

  val ById: Map[String, FunctionCall => Result] = Map("tag" -> tag)

  /** The tags whose text is what stands in the `<nowiki>` around it, as SyntaxHighlight wants. */
  private val WithoutNowiki = Set("syntaxhighlight", "source")

  /** Where the attributes begin: after the name and the text. */
  private val AttributesAt = 2

  private def tag(call: FunctionCall): Result =
    val name = Stretch.lowerCase(Php.trimmed(Marks.removed(call.first)))
    val content = Option.when(call.has(1))(call.whole(1))
    val attributes = VectorMap.from:
      (AttributesAt until call.size).iterator
        .map(call.named)
        .flatMap(argument => argument.name.map(_ -> unquoted(argument.value)))
    val run = call.run
    Text:
      if run.site.syntax.words.extensionTags(name) then
        val text = if WithoutNowiki(name) then
          content.map(run.marks.withoutNowiki(_).getOrElse(throw Unsupported.TooLong))
        else content
        run.hold(text.fold(0L)(_.length.toLong))
        run.marks.add(Tag(name, "", attributes.toVector, text, s"</$name>"))
      else
        val written = attributes.map: (attribute, value) =>
          Marks.attribute(attribute, Marks.removed(value))
        val opening = s"<$name${written.mkString}"
        content.fold(s"$opening/>")(text => s"$opening>$text</$name>")

  /** `value` without the quotation marks around it, whichever they are. */
  private def unquoted(value: String): String =
    value match
      case "\"\"" | "''"  => ""
      case Quoted(inside) => inside
      case _              => value

  private val Quoted = "(?s)[\"'](.+)[\"']".r
