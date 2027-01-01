package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import java.nio.charset.StandardCharsets.UTF_8
import java.text.Normalizer

import scala.collection.mutable
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.title.{FirstLetter, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.CharacterReferences
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{MessageAnswer, ScriptPage, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, LuaTable}

import DataFunctions.*

/** `mw.ext.data`: the tables of Commons (`JCLuaLibrary.php` of the extension JsonConfig). */
private[lua] final class DataFunctions(page: ScriptPage, exchange: Exchange):

  import exchange.{fail, field, set, text}

  /** The JSON of each table that a module of the page asked for, `None` when it is not there. */
  private val known = mutable.HashMap.empty[TitleText, Option[String]]

  def functions: Vector[(String, Arguments => Array[Value])] = Vector("get" -> get)

  private def get(call: Arguments): Array[Value] =
    val name = exchange.string("get", call, 1)
    val language = call(Second) match
      case Nil => Some(page.languageOf(page.title))
      case _   =>
        val code = Utf8.repaired(exchange.string("get", call, Second))
        if code == AsItIs then None
        else if LanguageTable.isValid(code) then
          Some(LanguageTable.of(code).flatMap(_.now).getOrElse(code))
        else fail("bad argument #2 to \"get\" (not a valid language code)")
    exchange.parsing(name)
    val title = titleOf(Utf8.repaired(name))
      .getOrElse(fail("bad argument #1 to \"get\" (not a valid title)"))
    known.getOrElseUpdate(title, asked(title)) match
      case None       => Array(Bool.False)
      case Some(json) =>
        val source = LuaString.of(json)
        exchange.parsing(source)
        val table = exchange.toLua(TabularData.read(source, language, exchange.holding()))
        language.foreach(code => tellLicence(table, code))
        Array(table)

  private def asked(title: TitleText): Option[String] =
    if !page.expensive() then fail("too many expensive function calls")
    page.data(title)

  /** Writes what the licence of `table` is called and where it is. That comes from messages of the
    * wiki in its own language: one that the site does not have is asked for by the module that
    * reads it, and stops it when it is not known.
    */
  private def tellLicence(table: Value, language: String): Unit = table match
    case table: LuaTable =>
      field(table, "license") match
        case licence: LuaTable =>
          val code = field(licence, "code") match
            case code: LuaString => code.utf8
            case _               => ""
          val unknown = Vector("text" -> "name", "url" -> "url").flatMap: (name, kind) =>
            val key = s"jsonconfig-license-$kind-$code"
            val written =
              page.site.messages.get(key).filter(_ => language == page.site.general.lang)
            written.foreach(word => set(licence, name, text(word)))
            Option.when(written.isEmpty)(name -> key)
          if unknown.nonEmpty then
            // mw.loadData takes no table that has one
            licence.hidesMetatable = true
            licence.metatable = Some(
              exchange.library(
                "__index" -> (call =>
                  Array(call(Second) match
                    case name: LuaString =>
                      unknown
                        .find((one, _) => one == name.utf8)
                        .fold(Nil)((_, key) => text(ofLicence(key, language)))
                    case _ => Nil)
                )
              )
            )
        case _ => ()
    case _ => ()

  private def ofLicence(key: String, language: String): String =
    if language != page.site.general.lang then throw Unsupported(Kind.MessageNotKnown(key))
    page.messageOf(key) match
      case MessageAnswer.Found(text) => text
      case MessageAnswer.Missing     => page.withoutMessage(key)

  /** The table that `name` stands for, `None` when it is no name of one
    * (`JCSingleton::normalizeTitleString`). One of a map or a chart is read as another thing.
    */
  private def titleOf(name: String): Option[TitleText] =
    val read = Normalizer.normalize(CharacterReferences.decoded(name), Normalizer.Form.NFC)
    // No more than a blank at each end is left, and a line's end is refused
    val whole = Blanks.replaceAllIn(read, " ").stripPrefix(" ").stripSuffix(" ")
    val written = whole.stripPrefix(":").stripPrefix(" ")
    val length = written.getBytes(UTF_8).length
    if length == 0 || length > MostBytes || Refused.findFirstIn(written).isDefined then None
    else if Others.findFirstIn(written).isDefined then
      throw Unsupported(Kind.NoLuaFunction("mw.ext.data.get"))
    else
      Option.when(Table.findFirstIn(written).isDefined)(
        TitleText(FirstLetter.ofTitle(written, "en"))
      )

private[lua] object DataFunctions:
  private val Second = 2

  /** In place of a language: the table with its texts in all of them. */
  private val AsItIs = "_"

  private val MostBytes = 255
  private val Blanks: Regex =
    "[ _\\xA0\\x{1680}\\x{180E}\\x{2000}-\\x{200A}\\x{2028}\\x{2029}\\x{202F}\\x{205F}\\x{3000}]+".r

  /** Signs that no title has, an escape or a code of a character, marks of direction, a relative
    * path, a signature and a second colon.
    */
  private val Refused: Regex = Vector(
    "[^ %!\"$&'()*,\\-./0-9:;=?@A-Z\\\\^`a-z~+\\x{0080}-\\x{10FFFF}]",
    "%[0-9A-Fa-f]{2}",
    "&[A-Za-z0-9\\x{0080}-\\x{10FFFF}]+;",
    "[\\x{200E}\\x{200F}\\x{202A}-\\x{202E}\\x{FFFD}]",
    "(?:/|^)\\.{1,2}(?:/|$)",
    "~~~",
    "^:"
  ).mkString("|").r

  private val Table: Regex = ".\\.tab\\z".r
  private val Others: Regex = ".\\.(?:map|chart)\\z".r
