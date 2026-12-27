package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.util.Base64

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, ScriptPage, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.*

import Svg.*

/** What `mw.svg` asks of the host (`SvgLibrary.php`). */
private[lua] final class Svg(page: ScriptPage, exchange: Exchange):

  import exchange.{failType, machine, text}

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "createSvgString" -> (call => Array(image("toString", call))),
    "createImgTag" -> imageTag
  )

  def options: LuaTable =
    exchange.table("ALLOWED_IMG_ATTRIBUTES" -> exchange.table(Allowed.map(_ -> Bool.True)*))

  private def image(name: String, call: Arguments): LuaString =
    val content = exchange.string(name, call, 1)
    val named = attributes(name, call, Second)
    val address = "xmlns" -> LuaString.of("http://www.w3.org/2000/svg")
    val all =
      if named.exists((name, _) => name == "xmlns") then
        named.map((name, value) => if name == "xmlns" then address else name -> value)
      else named :+ address
    val opening = all.map((name, value) => s""" $name="${inAttribute(value)}"""").mkString
    val out = Buffer(machine)
    out.write(LuaString.of(s"<svg$opening>"))
    out.write(content)
    out.write(LuaString.of("</svg>"))
    out.text

  private def imageTag(call: Arguments): Array[Value] =
    val source = image("toImage", call)
    machine.meter.steps(source.length.toLong)
    val checked = attributes("toImage", call, Third).flatMap: (name, value) =>
      // Its check looks at the rest of the text again and again, but at no text that is too long
      if name == "style" && value.length <= StyleText.Longest then
        machine.meter.steps(value.length.toLong * value.length / Meter.BytesOfStep)
      if Allowed.contains(name) then allowed(name, Utf8.repaired(value)).map(name -> _)
      // Those that MediaWiki lets through besides, which `setImgAttribute` refuses
      else if name.startsWith("data-") || name.startsWith("xmlns:") then refuse()
      else None
    val address = s"data:image/svg+xml;base64,${Base64.getEncoder.encodeToString(source.bytes)}"
    val written = (checked :+ ("src" -> address))
      .map((name, value) => s""" $name="${inAttribute(LuaString.of(value))}"""")
    Array(text(page.html(s"<img${written.mkString}>")))

  /** A table of texts by names. */
  private def attributes(name: String, call: Arguments, number: Int): Vector[(String, LuaString)] =
    exchange.toPhp(call(number)) match
      case Php.Entries(all) =>
        all.map:
          case (key, Php.Text(value)) =>
            exchange.parsing(value)
            Exchange.keyText(key) -> value
          case (key, Php.Whole(value)) => Exchange.keyText(key) -> LuaString.of(value.toString)
          case _                       => refuse()
      case _ => failType(name, number, "table", call(number))

private[lua] object Svg:
  private val Second = 2
  private val Third = 3

  /** The attributes of the image that a module may give. */
  private val Allowed = Vector("width", "height", "class", "id", "alt", "title", "style")

  private def refuse(): Nothing = throw Unsupported(Kind.NoLuaFunction("mw.svg"))

  /** The value of an attribute as MediaWiki lets it through (`Sanitizer::validateAttributes`,
    * `Html::expandAttributes`), `None` when it leaves the attribute out.
    */
  private def allowed(name: String, value: String): Option[String] = name match
    case "style" => Some(StyleText.checked(value).getOrElse(refuse()))
    case "id"    =>
      Option.when(value.nonEmpty):
        Blank.replaceAllIn(
          value.substring(0, value.offsetByCodePoints(0, LongestId.min(lengthOf(value)))),
          "_"
        )
    case "class" =>
      Option.when(value.nonEmpty)(value.split(' ').filter(_.nonEmpty).distinct.mkString(" "))
    case _ => Some(value)

  private def lengthOf(text: String): Int = text.codePointCount(0, text.length)

  private val LongestId = 1024
  private val Blank = "[\t\n\f\r ]".r

  /** `Sanitizer::encodeAttribute`; what is not UTF-8 is an empty text. */
  private def inAttribute(value: LuaString): String =
    Utf8.valid(value).fold("")(text => Lines.in(Escaping.htmlWithApostrophe(text)))

  private val Lines = Escaping.Replacements("\n" -> "&#10;", "\r" -> "&#13;", "\t" -> "&#9;")
