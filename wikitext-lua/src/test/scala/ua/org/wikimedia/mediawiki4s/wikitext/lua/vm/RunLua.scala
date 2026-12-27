package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.HexFormat
import java.util.concurrent.atomic.AtomicReference

/** Runs a chunk as `docker/wikitext/lua.php` does, with the same `show.lua` around it. */
private[vm] object RunLua:
  import SavedChunk.Answer

  private val Show = Files.readString(Path.of("docker/wikitext/show.lua"))

  /** Lua's 16,000 calls in calls need more stack than a thread has of itself. */
  private val StackBytes = 1L << 30

  def onDeepStack[A](run: => A): A =
    val answer = AtomicReference[Option[Either[Throwable, A]]](None)
    val runs: Runnable = () =>
      answer.set(
        Some(
          try Right(run)
          catch case failure: Throwable => Left(failure)
        )
      )
    val thread = Thread(None.orNull, runs, "lua", StackBytes)
    thread.start()
    thread.join()
    answer.get.fold(sys.error("no answer"))(_.fold(throw _, identity))

  def apply(lua: String): Answer = apply(LuaString.of(lua))

  def apply(lua: LuaString): Answer =
    SyntaxReader.read(lua, "=case") match
      case Left(error) => Answer.Error(text(shown(error.value)))
      case Right(read) => run(read)

  private def run(chunk: Chunk): Answer =
    val machine = Machine(Meter())
    BaseLibrary.open(machine)
    // Until there is a library of texts
    val ofTexts = LuaTable(Meter(), 0, 1)
    ofTexts.set(Events.Index, LuaTable(Meter(), 0, 0))
    machine.texts = Some(ofTexts)
    val show = SyntaxReader.read(LuaString.of(Show), "=show").fold(throw _, identity)
    try
      val shown = machine.call(
        machine.load(show, machine.globals),
        Array(machine.load(chunk, machine.globals))
      )
      shown(0) match
        case table: LuaTable =>
          val values = Vector.tabulate(table.length)(n => text(table.get(n + 1)))
          if values(0) == "boolean:true" then Answer.Results(values.drop(1))
          else Answer.Error(values(1))
        case other => sys.error(other.kind)
    catch
      case stopped: Meter.Stopped     => Answer.Stopped(stopped.limit.toString)
      case failed: LuaError.InHandler => Answer.Stopped(failed.getMessage)

  private def shown(value: Value): Value = value match
    case name: LuaString => LuaString("string:".getBytes(UTF_8) ++ name.bytes)
    case other           => other

  private def text(value: Value): String = value match
    case shown: LuaString if String(shown.bytes, UTF_8).getBytes(UTF_8).sameElements(shown.bytes) =>
      shown.utf8
    case shown: LuaString =>
      s"bytes:${HexFormat.of.formatHex(shown.bytes.drop("string:".length))}"
    case other => other.kind
