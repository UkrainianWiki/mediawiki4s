package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ScriptPage, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, LuaTable}

import MessageFunctions.*

/** What `mw.message` asks of the host (`MessageLibrary.php`): messages of the wiki, whose texts are
  * known in its own language only, and texts that a module gives.
  */
private[lua] final class MessageFunctions(page: ScriptPage, exchange: Exchange):

  import exchange.{fail, field, text}

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "plain" -> (call => Array(text(filled(call.table(1))))),
    "check" -> (call => Array(Bool(check(call.text(1).utf8, call.table(Second)))))
  )

  def options: LuaTable = exchange.table("lang" -> text(page.languageOf(page.title)))

  private def read(text: LuaString): String =
    exchange.parsing(text)
    Utf8.repaired(text)

  /** The text of what `data` describes, `None` when the wiki has no such message. */
  private def written(data: LuaTable): Option[String] =
    val language = languageOf(data)
    field(data, "rawMessage") match
      case text: LuaString => Some(read(text))
      case _               =>
        if language != page.site.general.lang then throw Unsupported(Kind.NoLanguage(language))
        val keys = values(field(data, "keys")).collect { case Php.Text(key) => read(key) }
        keys
          .flatMap: key =>
            Some(page.site.messages.getOrElse(key, throw Unsupported(Kind.MessageNotKnown(key))))
          .headOption

  private def languageOf(data: LuaTable): String = field(data, "lang") match
    case text: LuaString =>
      val code = read(text)
      if !LanguageTable.isValid(code) then fail(s"language code '$code' is invalid")
      code
    case _ => page.site.general.lang

  private def values(value: Value): Vector[Php] = exchange.toPhp(value) match
    case Php.Entries(all) => all.map((_, value) => value)
    case _                => Vector.empty

  private def check(what: String, data: LuaTable): Boolean =
    val found = written(data)
    what match
      case "exists"     => found.isDefined
      case "isBlank"    => found.forall(_.isEmpty)
      case "isDisabled" => found.forall(text => text.isEmpty || text == "-")
      case _            => fail("invalid what for 'messageCheck'")

  /** The text with its parameters in it, each `$1` once: what a parameter brings is not read. */
  private def filled(data: LuaTable): String =
    val message = written(data).getOrElse("")
    val language = languageOf(data)
    val all = values(field(data, "params")).map(parameter(_, language))
    Parameter.replaceAllIn(message, found => Regex.quoteReplacement(filledIn(found.group(1), all)))

  /** What `$digits` becomes: with fewer than ten parameters `$10` is the first and a 0. */
  private def filledIn(digits: String, all: Vector[String]): String =
    digits.inits
      .takeWhile(_.nonEmpty)
      .filterNot(_.startsWith("0"))
      .flatMap(number =>
        number.toIntOption.flatMap(n => all.lift(n - 1)).map(_ + digits.drop(number.length))
      )
      .nextOption()
      .getOrElse(s"$$$digits")

  private def parameter(value: Php, language: String): String = value match
    case Php.Entries(all) =>
      all.headOption match
        case Some((key, number)) if Exchange.keyText(key) == "num" =>
          page.language(language).number(read(Uri.written(number)), isGrouped = true)
        case Some((_, raw)) => read(Uri.written(raw))
        case None           => ""
    case other => read(Uri.written(other))

private[lua] object MessageFunctions:
  private val Second = 2
  private val Parameter = "\\$(\\d+)".r
