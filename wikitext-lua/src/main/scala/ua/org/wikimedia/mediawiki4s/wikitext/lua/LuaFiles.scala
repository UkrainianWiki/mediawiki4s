package ua.org.wikimedia.mediawiki4s.wikitext.lua

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Chunk, LuaString, SyntaxReader}

/** Scribunto's own Lua files, and one of ours in place of its `ustring`, each read once. */
private[lua] object LuaFiles:

  /** What sets the libraries up, in this order. */
  val Init: String = "mwInit"
  val Mw: String = "mw"
  val Ustring: String = "mw.ustring"
  val Text: String = "mw.text"

  /** The files that `require` finds by these names. */
  private val ByName = Map(
    "package" -> "package",
    "libraryUtil" -> "libraryUtil",
    "strict" -> "strict",
    "bit32" -> "bit32",
    "bit" -> "luabit/bit",
    "hex" -> "luabit/hex",
    "luabit.bit" -> "luabit/bit",
    "luabit.hex" -> "luabit/hex",
    Init -> Init,
    Mw -> Mw,
    Ustring -> Ustring,
    Text -> Text
  )

  private val OurUstring = "ustring"

  private lazy val chunks: Map[String, Chunk] =
    ByName.map((name, file) =>
      name -> read(s"scribunto/$file", s"@${name.replace('.', '/')}.lua")
    ) +
      (OurUstring -> read(OurUstring, s"@$OurUstring.lua"))

  /** The file that `require(name)` runs. */
  def required(name: String): Option[Chunk] = chunks.get(name)

  private def read(file: String, name: String): Chunk =
    val text = Using.resource(getClass.getResourceAsStream(s"$file.lua"))(_.readAllBytes)
    SyntaxReader.read(LuaString(text), name).fold(throw _, identity)
