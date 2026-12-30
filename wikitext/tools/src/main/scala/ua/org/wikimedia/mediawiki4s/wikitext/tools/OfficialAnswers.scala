package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.util.concurrent.{
  ExecutionException,
  Executors,
  ThreadFactory,
  TimeUnit,
  TimeoutException
}

import scala.concurrent.duration.*

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.languagenames.AllLanguageNames
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.*

/** What our modules give for MediaWiki's own tests, by the lines that `parser-features/official.py`
  * writes for every parser: the wikis, then the cases. A case has as long as other parsers have.
  */
object OfficialAnswers:

  /** As `LIMITS` of `parser-features/run.py`. */
  val Patience: FiniteDuration = 10.seconds

  private[tools] val ThreadName: String = "official-case"

  /** For each case `{"id","text"}`, or `{"id","failed"}` with `slow` when it took too long. */
  def to(lines: Vector[ujson.Value], patience: FiniteDuration = Patience): Vector[ujson.Obj] =
    val (wikis, cases) = lines.partition(_.obj.contains("wiki"))
    val byName = wikis.map(wiki => wiki("wiki").str -> Wiki(wiki)).toMap
    val threads = Executors.newCachedThreadPool(Daemons)
    // `close` would wait for a case that goes on after its time.
    try
      cases.map: line =>
        val made = threads.submit(() => byName(line("site").str).expanded(PageCase.of(line)))
        val answer = ujson.Obj("id" -> line("id"))
        try answer("text") = made.get(patience.toMillis, TimeUnit.MILLISECONDS)
        catch
          case thrown: ExecutionException => answer("failed") = thrown.getCause.toString
          case _: TimeoutException        =>
            made.cancel(true)
            answer("failed") = "slow"
            answer("slow") = true
        answer
    finally threads.shutdown()

  /** One that goes on after its time does not keep the program. */
  private object Daemons extends ThreadFactory:
    def newThread(work: Runnable): Thread =
      val thread = Thread(work, ThreadName)
      thread.setDaemon(true)
      thread

  /** A wiki of the tests with its items. */
  private final class Wiki(line: ujson.Value):
    private val told = Answers.read(Iterator(line("site").render()))
    private val limits = line("site")("limits").obj

    private val modules =
      val name = s"${told.site.general.lang}wiki"
      val texts = line("entities").arr.map(ujson.write(_)).toVector
      val settings = WikidataSettings(
        name,
        limits.get("entities").fold(Int.MaxValue)(_.num.toInt),
        told.site.general.server,
        told.site.general.sitename,
        hasMaps = true
      )
      val named = LuaModules().naming(AllLanguageNames)
      if texts.isEmpty then named
      else named.having(Wikidata(EntityTexts.of(texts, name), settings))

    private val ofPage =
      limits
        .get("expensive")
        .fold(Limits.Default)(most => Limits.Default.copy(expensive = most.num.toInt))

    def expanded(page: PageCase): String =
      Expander(told.site, page.source(told.site.syntax), ofPage, modules)
        .expand(PageTitle(page.title), page.text, told.at, PageState.Unsaved)
        .text
