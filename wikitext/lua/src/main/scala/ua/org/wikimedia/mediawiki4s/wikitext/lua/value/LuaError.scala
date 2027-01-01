package ua.org.wikimedia.mediawiki4s.wikitext.lua.value

/** What a program throws, or Lua for it: any value, mostly a text with the place. The one thing
  * that `pcall` catches.
  */
private[mediawiki4s] final class LuaError(val value: Value)
    extends RuntimeException("", None.orNull, false, false):

  /** As PHP gets it, up to a zero byte. */
  override def getMessage: String = value match
    case text: LuaString => LuaString.ofRaw(Raw.cString(text.raw)).utf8
    case number: Num     => NumberText.written(number.value)
    case _               => "unknown error"

private[mediawiki4s] object LuaError:

  /** An error in what an `xpcall` runs at an error, or in what runs at one after a limit of Lua was
    * passed. LuaSandbox lets no program catch it, so this is no [[LuaError]].
    */
  final class InHandler(message: String) extends RuntimeException(message)
