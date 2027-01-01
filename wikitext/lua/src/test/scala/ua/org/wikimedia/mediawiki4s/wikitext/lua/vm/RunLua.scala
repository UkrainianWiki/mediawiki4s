package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Duration, Instant}
import java.util.HexFormat
import java.util.concurrent.atomic.AtomicReference

import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaLimits
import ua.org.wikimedia.mediawiki4s.wikitext.lua.lib.Libraries
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaError, LuaString, Value}

/** Runs a chunk as `docker/wikitext/lua.php` does, with the same `show.lua` around it. */
private[lua] object RunLua:
  import SavedChunk.Answer

  private val Show = Files.readString(Path.of("docker/wikitext/show.lua"))

  /** Lua's 16,000 calls in calls need more stack than a thread has of itself. */
  private val StackBytes = 1L << 30

  val WorkStopped: Answer =
    Answer.Stopped("The maximum execution time for this script was exceeded")
  val MemoryStopped: Answer = Answer.Stopped("not enough memory")

  def onDeepStack[A](run: => A): A = onDeepStack(Duration.ZERO)(run)

  /** Fails when `run` takes longer than `most`; no `most` is as long as it takes. */
  def onDeepStack[A](most: Duration)(run: => A): A =
    val answer = AtomicReference[Option[Either[Throwable, A]]](None)
    val runs: Runnable = () =>
      answer.set(
        Some(
          try Right(run)
          catch case failure: Throwable => Left(failure)
        )
      )
    val thread = Thread(None.orNull, runs, "lua", StackBytes)
    // One that does not end must not hold up the end of the tests
    thread.setDaemon(true)
    thread.start()
    thread.join(most.toMillis)
    answer.get.fold(sys.error(s"no answer in $most"))(_.fold(throw _, identity))

  def apply(lua: String): Answer = apply(LuaString.of(lua))

  def apply(lua: LuaString): Answer = apply(lua, LuaLimits.Default)

  def apply(lua: LuaString, limits: LuaLimits): Answer =
    Chunk.read(lua, "=case") match
      case Left(error) => Answer.Error(text(shown(error.value)))
      case Right(read) => run(read, limits)

  private def run(chunk: Chunk, limits: LuaLimits): Answer =
    val machine = Machine(Meter(limits))
    Libraries.open(machine, () => Instant.now())
    val show = Chunk.read(LuaString.of(Show), "=show").fold(throw _, identity)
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
      case stopped: Meter.Stopped     => told(stopped.limit)
      case failed: LuaError.InHandler => Answer.Stopped(failed.getMessage)

  private def told(limit: Meter.Limit): Answer = limit match
    case Meter.Limit.Work   => WorkStopped
    case Meter.Limit.Memory => MemoryStopped
    case other              => Answer.Stopped(other.toString)

  private def shown(value: Value): Value = value match
    case name: LuaString => LuaString("string:".getBytes(UTF_8) ++ name.bytes)
    case other           => other

  private def text(value: Value): String = value match
    case shown: LuaString if String(shown.bytes, UTF_8).getBytes(UTF_8).sameElements(shown.bytes) =>
      shown.utf8
    case shown: LuaString =>
      s"bytes:${HexFormat.of.formatHex(shown.bytes.drop("string:".length))}"
    case other => other.kind
