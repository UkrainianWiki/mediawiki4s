package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.Chunk

/** Scribunto's own Lua files, that of TemplateStyles, and one of ours in place of Scribunto's
  * `ustring`, each read once.
  */
private[lua] object LuaFiles:

  /** What sets the libraries up, in this order. */
  val Init: String = "mwInit"
  val Mw: String = "mw"
  val Ustring: String = "mw.ustring"
  val Text: String = "mw.text"
  val Uri: String = "mw.uri"
  val Html: String = "mw.html"
  val Hash: String = "mw.hash"
  val Svg: String = "mw.svg"
  val Site: String = "mw.site"
  val Title: String = "mw.title"
  val Language: String = "mw.language"
  val Message: String = "mw.message"
  val Styles: String = "mw.ext.TemplateStyles"

  /** The files that `require` finds by these names. */
  private val ByName: Map[String, String] = Map(
    "package" -> "package",
    "libraryUtil" -> "libraryUtil",
    "strict" -> "strict",
    "bit32" -> "bit32",
    "bit" -> "luabit/bit",
    "hex" -> "luabit/hex",
    "luabit.bit" -> "luabit/bit",
    "luabit.hex" -> "luabit/hex"
  )

  /** Those that are named in errors as they are, and not as a path. */
  private val Libraries =
    Vector(Init, Mw, Ustring, Text, Uri, Html, Hash, Svg, Site, Title, Language, Message, Styles)

  private val OurUstring = "ustring"

  private lazy val chunks: Map[String, Chunk] =
    ByName.map((name, file) =>
      name -> read(s"scribunto/$file", s"@${name.replace('.', '/')}.lua")
    ) ++ Libraries.map(name => name -> read(s"scribunto/$name", s"@$name.lua")) +
      (OurUstring -> read(OurUstring, s"@$OurUstring.lua"))

  /** The file that `require(name)` runs. */
  def required(name: String): Option[Chunk] = chunks.get(name)

  private def read(file: String, name: String): Chunk =
    val text = Using.resource(LuaModules.getClass.getResourceAsStream(s"$file.lua"))(_.readAllBytes)
    Chunk.read(LuaString(text), name).fold(throw _, identity)
