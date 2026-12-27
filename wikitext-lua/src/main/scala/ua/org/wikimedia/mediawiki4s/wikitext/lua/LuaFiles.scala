package ua.org.wikimedia.mediawiki4s.wikitext.lua

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Chunk, LuaString, SyntaxReader}

/** Scribunto's own Lua files, each read once. */
private[lua] object LuaFiles:

  /** What sets the libraries up, in this order. */
  val Init: String = "mwInit"
  val Mw: String = "mw"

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
    Mw -> Mw
  )

  private lazy val chunks: Map[String, Chunk] =
    ByName.map((name, file) => name -> read(file, s"@${name.replace('.', '/')}.lua"))

  /** The file that `require(name)` runs. */
  def required(name: String): Option[Chunk] = Option.when(ByName.contains(name))(chunks(name))

  private def read(file: String, name: String): Chunk =
    val text = Using.resource(getClass.getResourceAsStream(s"scribunto/$file.lua"))(_.readAllBytes)
    SyntaxReader.read(LuaString(text), name).fold(throw _, identity)
