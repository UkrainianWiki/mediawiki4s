package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{MessageAnswer, ScriptPage, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, Buffer, LuaTable, Meter}

import MessageFunctions.*

/** What `mw.message` asks of the host (`MessageLibrary.php`): messages of the wiki, whose texts are
  * known in its own language only, and texts that a module gives.
  */
private[lua] final class MessageFunctions(page: ScriptPage, exchange: Exchange):

  import exchange.{fail, field, machine, text}

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "plain" -> (call => Array(filled(call.table(1)))),
    "check" -> (call => Array(Bool(check(call.text(1).utf8, call.table(Second)))))
  )

  def options: LuaTable = exchange.table("lang" -> text(page.languageOf(page.title)))

  private def read(text: LuaString): String =
    exchange.parsing(text)
    Utf8.repaired(text)

  /** The text of what `data` describes, or the key of the message that the wiki does not have: the
    * first of its messages that is there and has a text, else the last of all
    * (`Message::fetchMessage`).
    */
  private def written(data: LuaTable): Either[String, String] =
    val language = languageOf(data)
    field(data, "rawMessage") match
      case text: LuaString => Right(read(text))
      case _               =>
        if language != page.site.general.lang then throw Unsupported(Kind.NoLanguage(language))
        val keys = values(field(data, "keys")).collect { case Php.Text(key) => read(key) }
        // The software's own text is asked for, and only the wiki's is known
        if field(data, "useDB") eq Bool.False then
          throw Unsupported(Kind.MessageNotKnown(keys.headOption.getOrElse("")))
        val texts = keys.iterator.map(textOf)
        texts.find(_.exists(_.nonEmpty)).orElse(keys.lastOption.map(textOf)).getOrElse(Left(""))

  /** Each is asked for only once a page, also when it is read again here. */
  private def textOf(key: String): Either[String, String] = page.messageOf(key) match
    case MessageAnswer.Found(text) => Right(text)
    case MessageAnswer.Missing     => Left(key)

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
    val found = written(data).toOption
    what match
      case "exists"     => found.isDefined
      case "isBlank"    => found.forall(_.isEmpty)
      case "isDisabled" => found.forall(text => text.isEmpty || text == "-")
      case _            => fail("invalid what for 'messageCheck'")

  /** The text with its parameters in it, each `$1` once: what a parameter brings is not read. */
  private def filled(data: LuaTable): LuaString = written(data) match
    case Right(message) => filled(message, data)
    case Left(key)      => LuaString.of(page.withoutMessage(key))

  private def filled(message: String, data: LuaTable): LuaString =
    val language = languageOf(data)
    val all = values(field(data, "params")).map(value => LuaString.of(parameter(value, language)))
    val out = Buffer(machine)
    val end = Parameter
      .findAllMatchIn(message)
      .foldLeft(0): (from, found) =>
        machine.meter.steps(Meter.StepsOfReading)
        out.write(LuaString.of(message.substring(from, found.start)))
        chosen(found.group(1), all) match
          case Some((value, length)) =>
            out.write(value)
            found.start(1) + length
          case None => found.start
    out.write(LuaString.of(message.substring(end)))
    out.text

  /** The parameter that `$digits` stands for, and how many of the digits are its number: with fewer
    * than ten parameters `$10` is the first and a 0.
    */
  private def chosen(digits: String, all: Vector[LuaString]): Option[(LuaString, Int)] =
    Option
      .unless(digits.startsWith("0"))(digits.take(all.length.toString.length))
      .iterator
      .flatMap(_.inits)
      .takeWhile(_.nonEmpty)
      .flatMap(number =>
        number.toIntOption.flatMap(n => all.lift(n - 1)).map(value => value -> number.length)
      )
      .nextOption()

  private def parameter(value: Php, language: String): String = value match
    case Php.Entries(all) =>
      all.headOption match
        case Some((key, number)) if Exchange.keyText(key) == "num" =>
          machine.meter.steps(Meter.StepsOfWords)
          page.language(language).number(read(Uri.written(number)), isGrouped = true)
        case Some((_, raw)) => read(Uri.written(raw))
        case None           => ""
    case other => read(Uri.written(other))

private[lua] object MessageFunctions:
  private val Second = 2
  private val Parameter = "\\$(\\d+)".r
