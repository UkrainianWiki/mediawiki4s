package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.util.concurrent.{Callable, ConcurrentHashMap, ExecutionException, FutureTask}

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ScriptPage, Scripting, Scripts}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.{LanguageTable, ScriptRun}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaError, LuaString}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.Chunk

import LuaModules.*

/** Runs the Lua modules that pages call by `{{#invoke:…}}`, as MediaWiki 1.47 does with Scribunto,
  * for an [[ua.org.wikimedia.mediawiki4s.wikitext.expand.Expander]]. The modules come from its page
  * source. They get nothing else: no files, no network and no clock but the time of the expansion.
  *
  * What Scribunto has and this does not is never left out in silence: a module that looks for it
  * leaves the call as it is written, with a problem that names it.
  *
  * It keeps the modules that it has read, by their names and as long as there is this one, so use
  * one for all pages of a wiki. Several threads may use it at once. Each page, also one that calls
  * no module, is expanded on a thread of its own with much room for calls in one another, and on
  * that thread its page source is asked.
  */
final class LuaModules private (
    limits: LuaLimits,
    absent: Set[String],
    extensions: Vector[LuaExtension]
) extends Scripting:

  def this(limits: LuaLimits) = this(limits, Set.empty, Vector.empty)

  /** One with [[LuaLimits.Default]]. */
  def this() = this(LuaLimits.Default)

  /** One for a wiki that does not have `libraries` either, by their names in Lua (`mw.wikibase`): a
    * module that looks for one of them finds `nil`, as it does there.
    */
  def without(libraries: Set[String]): LuaModules =
    LuaModules(limits, absent ++ libraries, extensions)

  /** One for a wiki that has the libraries of `extension` too. */
  def having(extension: LuaExtension): LuaModules =
    LuaModules(limits, absent, extensions :+ extension)

  private val chunks = ConcurrentHashMap[String, Written]()

  private[mediawiki4s] def functions: Set[String] = extensions.flatMap(_.parserFunctions).toSet
  private[mediawiki4s] def variables: Set[String] = extensions.flatMap(_.variables).toSet

  private[mediawiki4s] def languageName(code: String, language: Option[String]): String =
    val name = language.fold(LanguageNames.own(code))(LanguageNames.in(code, _))
    name.getOrElse(LanguageTable.standard(code))

  private[mediawiki4s] def begin(page: ScriptPage): Scripts =
    ScriptRun(page, limits, absent, extensions, read)

  /** The module `name`, whose text is `text`, read again only when that has changed. */
  private def read(name: String, text: String): Either[LuaError, Chunk] =
    Option(chunks.get(name))
      .filter(_.text == text)
      .getOrElse:
        val written = Written(text, Chunk.read(LuaString.of(text), s"=$name"))
        chunks.put(name, written)
        written
      .chunk

  private[mediawiki4s] def expanding[A](expand: => A): A =
    val task = FutureTask[A](() => expand)
    val thread = Thread(Thread.currentThread.getThreadGroup, task, "wikitext-lua", StackBytes)
    thread.setDaemon(true)
    thread.start()
    result(task, thread, wasInterrupted = false)

  /** What `task` gives. An interrupt is passed on to it, where the page source may see it. */
  @tailrec
  private def result[A](task: FutureTask[A], thread: Thread, wasInterrupted: Boolean): A =
    val ended =
      try Some(task.get())
      catch
        case failed: ExecutionException =>
          if wasInterrupted then Thread.currentThread.interrupt()
          throw failed.getCause
        case _: InterruptedException =>
          thread.interrupt()
          None
    ended match
      case Some(value) =>
        if wasInterrupted then Thread.currentThread.interrupt()
        value
      case None => result(task, thread, wasInterrupted = true)

object LuaModules:

  /** Room for as many calls in one another as Lua allows; the computer gives only what is used. */
  private val StackBytes = 1L << 30

  private final case class Written(text: String, chunk: Either[LuaError, Chunk])
