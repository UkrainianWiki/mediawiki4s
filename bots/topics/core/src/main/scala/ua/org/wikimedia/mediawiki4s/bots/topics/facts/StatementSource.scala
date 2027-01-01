package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.io.{BufferedReader, FilterInputStream, IOException, InputStream, InputStreamReader}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

import scala.annotation.tailrec
import scala.collection.mutable
import scala.concurrent.duration.*

import sttp.client4.*
import sttp.model.Uri.{QuerySegment, QuerySegmentEncoding}
import sttp.model.{HeaderNames, Uri}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId

/** Which items' statements are wanted. A wiki is `{language}.{project}`, such as `uk.wikipedia`. */
enum Scope:
  /** Every item. */
  case Whole

  /** Items with a page (an article, a category) on the wiki. */
  case PagesOf(wiki: String)

  /** Items that a category of the wiki names by P301, P971 or P4224. */
  case TopicsOf(wiki: String)

/** The statements with `property` of the items in `scope`. */
final case class Wanted(property: Property, scope: Scope):

  /** Whether it has every statement of `other`: it is the same set, or that of every item. */
  def covers(other: Wanted): Boolean =
    property == other.property && (scope == Scope.Whole || scope == other.scope)

/** What a fetch tells of a set: its `attempt` (the first is 1) starts when `rows` is `None`, and
  * has given the set whole, in that many rows, when it is `Some`.
  */
final case class Progress(wanted: Wanted, attempt: Int, rows: Option[Int])

/** Why the statements with `property` could not be fetched: what was wrong, in numbers, never the
  * text of an answer.
  *
  * @param unreachable
  *   whether no connection to the service could be made
  */
final case class StatementsError(property: Property, reason: String, unreachable: Boolean)
    extends RuntimeException(s"${property.text}: $reason")

/** Statements from a SPARQL query service at `endpoint`, asked one query after another, as GETs
  * through `http`, which tries a busy server again ([[dumps.Http]]). For Wikidata's service there
  * is [[StatementSource.wikidata]].
  *
  * The service may cut a long answer and still say 200 (seen on 24 December 2026), so each set of
  * statements is counted first and the answer is taken only when it is whole: its header, then a
  * line of two terms for each row, the last one ended, with as many rows as counted, one in a
  * thousand more or fewer, since the data changes between the two requests. The check holds the
  * answer against the service's own count, so it cannot find what both leave out.
  *
  * A set whose answer is not whole (a connection that breaks in the body, rows that are not as many
  * as counted, a line cut or not a row) is counted and asked again, after `pause`, three times in
  * all. Nothing of an attempt that failed is held. Nothing here limits a body that stalls without
  * the connection being reset: the fetch then waits as long as `http` does.
  */
final class StatementSource(http: Http, endpoint: Uri, pause: FiniteDuration => Unit)
    extends StatementAnswers:
  import StatementSource.*

  val origin: StatementOrigin = StatementOrigin.Service

  def day(today: LocalDate): LocalDate = today

  /** Waits between attempts with a sleep. */
  def this(http: Http, endpoint: Uri) =
    this(http, endpoint, wait => Thread.sleep(wait.toMillis))

  /** The statements of `wanted`, sets for `wiki`, as they are `today`; a statement of two sets is
    * held once.
    *
    * Fails with a [[StatementsError]] at the first set that cannot be fetched whole, and then gives
    * nothing. A statement whose subject or value is no item is counted, not held. A wiki's pages
    * without a single P31 are refused too, since a wiki's name that is mistyped gives that.
    */
  def fetch(wiki: String, wanted: Vector[Wanted], today: LocalDate): Statements =
    fetch(wiki, wanted, today, _ => ())

  /** [[fetch]], telling `report` of each attempt of each set. */
  def fetch(
      wiki: String,
      wanted: Vector[Wanted],
      today: LocalDate,
      report: Progress => Unit
  ): Statements =
    val builder = Statements.builder(wiki, today, wanted)
    wanted.foreach(set => whole(set, 1, report).addTo(builder, set.property))
    builder.result()

  /** The set's statements, from this attempt (the first is 1) or a later one. */
  @tailrec
  private def whole(wanted: Wanted, attempt: Int, report: Progress => Unit): Gathered =
    report(Progress(wanted, attempt, None))
    val result =
      try Right(attempted(wanted))
      catch case e: NotWhole => Left(e.reason)
    result match
      case Right((gathered, rows)) =>
        report(Progress(wanted, attempt, Some(rows.toInt)))
        gathered
      case Left(_) if attempt < Attempts =>
        pause(RetryWait)
        whole(wanted, attempt + 1, report)
      case Left(reason) =>
        throw StatementsError(
          wanted.property,
          s"$reason, after ${Attempts.toString} attempts",
          false
        )

  /** One attempt: the count and then the rows, the statements and the number of rows; [[NotWhole]]
    * when an answer is not whole.
    */
  private def attempted(wanted: Wanted): (Gathered, Long) =
    val property = wanted.property
    val counted = count(property, countQuery(wanted))
    wanted match
      case Wanted(Property.InstanceOf, Scope.PagesOf(wiki)) if counted == 0 =>
        throw StatementAnswers.noPages(wiki)
      case _ => ()
    val gathered = Gathered()
    val sent = ask(property, rowsQuery(wanted)) { in =>
      table(property, in) { (subject, value) =>
        for
          item <- itemOf(subject)
          target <- itemOf(value)
        do gathered.add(item, target)
      }
    }
    if math.abs(sent - counted) > counted / RowsForOneOff then
      throw NotWhole(s"${sent.toString} rows, ${counted.toString} counted")
    (gathered, sent)

  private def count(property: Property, query: String): Long =
    val answer = ask(property, query)(in => String(in.readNBytes(LongestCount), UTF_8))
    answer match
      case CountAnswer(plain, typed)               => Option(plain).getOrElse(typed).toLong
      case start if StatementSource.isStart(start) => throw NotWhole("the count is cut")
      case _ => throw StatementsError(property, "the count's answer is not a number", false)

  /** What `read` makes of the answer to `query`, given its body as it arrives. */
  private def ask[A](property: Property, query: String)(read: InputStream => A): A =
    // Whether the body had started when the connection failed: before that the client has tried
    // again itself.
    val started = AtomicBoolean(false)
    val response =
      try
        http.stream(addressOf(query), Headers) { in =>
          started.set(true)
          read(in)
        }
      catch
        case e @ (_: SttpClientException | _: IOException) if !Http.interrupted(e) =>
          val reason = s"the connection failed (${e.getClass.getSimpleName})"
          if started.get then throw NotWhole(reason)
          else throw StatementsError(property, reason, true)
    response.body.getOrElse(
      throw StatementsError(property, s"the service answered ${response.code.code.toString}", false)
    )

  /** The endpoint's address with `query`, every reserved character of it encoded: sttp leaves `;`
    * as it is otherwise, and the service takes it for the end of the value (400).
    */
  private def addressOf(query: String): Uri =
    endpoint.addQuerySegment(
      QuerySegment.KeyValue("query", query, QuerySegmentEncoding.All, QuerySegmentEncoding.All)
    )

object StatementSource:

  /** Wikidata's query service, on its new engine. */
  val Wikidata: Uri = uri"https://query-next.wikidata.org/sparql"

  /** A source of [[Wikidata]]'s statements, over a new connection for each request
    * ([[FreshConnections]]), which names `userAgent`.
    */
  def wikidata(userAgent: UserAgent): StatementSource =
    wikidata(userAgent, () => DefaultSyncBackend())

  private[topics] def wikidata(
      userAgent: UserAgent,
      open: () => Backend[Identity]
  ): StatementSource =
    val http = Http(FreshConnections(open), userAgent, wait => Thread.sleep(wait.toMillis))
    StatementSource(http, Wikidata)

  /** What a rule may ask of `wiki`'s categories and articles ([[Property.Rules]]). A `wiki` that is
    * not `{language}.{project}` is an `IllegalArgumentException`.
    */
  def forRules(wiki: String): Vector[Wanted] =
    requireWiki(wiki)
    val pages = Scope.PagesOf(wiki)
    Vector(
      Wanted(Property.SubclassOf, Scope.Whole),
      Wanted(Property.FieldOfOccupation, Scope.Whole),
      Wanted(Property.MainTopic, pages),
      Wanted(Property.CombinesTopics, pages),
      Wanted(Property.Contains, pages),
      Wanted(Property.InstanceOf, pages),
      Wanted(Property.InstanceOf, Scope.TopicsOf(wiki))
    )

  /** What judging articles by their statements asks beside what [[forRules]] gives
    * ([[Property.Judging]]): the chains that lead to a topic of every item, and of `wiki`'s pages
    * what their own statements say. "Has part" (P527) is not among them: "part of" is mostly its
    * mirror. A `wiki` as [[forRules]] takes it.
    */
  def forJudging(wiki: String): Vector[Wanted] =
    requireWiki(wiki)
    val chains = Vector(Property.PartOf, Property.FacetOf, Property.StudiedBy)
    val own = Vector(
      Property.Occupation,
      Property.FieldOfWork,
      Property.Genre,
      Property.MainSubject,
      Property.Sport
    )
    chains.map(Wanted(_, Scope.Whole)) ++ own.map(Wanted(_, Scope.PagesOf(wiki)))

  /** `sets` without those that another of them has ([[Wanted.covers]]), each once. */
  private[topics] def once(sets: Vector[Wanted]): Vector[Wanted] =
    val each = sets.distinct
    each.filterNot(set => each.exists(other => other != set && other.covers(set)))

  /** The statements of `wiki`'s pages with those of `properties` that [[forRules]] does not give; a
    * `wiki` as [[forRules]] takes it. Those of P361 are taken of the topics of its categories too:
    * a rule asks what a category's main topic is a part of, and that has no page here in one of
    * four cases. [[forJudging]] may have some of these sets, or a larger one ([[once]]).
    */
  def forTopics(wiki: String, properties: Set[Property]): Vector[Wanted] =
    requireWiki(wiki)
    val others = (properties -- Property.Rules).toVector.sorted
    others.map(Wanted(_, Scope.PagesOf(wiki))) ++
      others.filter(_ == Property.PartOf).map(Wanted(_, Scope.TopicsOf(wiki)))

  /** A language code and a project; the name goes into the queries as it is. */
  private val WikiShape = """[A-Za-z0-9-]+\.[A-Za-z]+"""

  /** Whether `text` has the form of a wiki's name, `{language}.{project}`. */
  def isWiki(text: String): Boolean = text.matches(WikiShape)

  private def requireWiki(wiki: String): Unit =
    require(isWiki(wiki), "a wiki is {language}.{project}, such as uk.wikipedia")

  private val Headers = Map(HeaderNames.Accept -> "text/tab-separated-values")

  /** How often a set whose answer is not whole is asked. */
  private val Attempts = 3

  private val RetryWait = 5.seconds

  /** An answer that did not come whole, so that the set is worth asking again. */
  private final class NotWhole(val reason: String) extends RuntimeException(reason)

  /** The statements of one attempt, held apart until it is known to be whole. */
  private final class Gathered:
    private val items = mutable.ArrayBuilder.ofLong()
    private val values = mutable.ArrayBuilder.ofLong()

    def add(item: ItemId, value: ItemId): Unit =
      items += item.value
      values += value.value

    def addTo(builder: Statements.Builder, property: Property): Unit =
      val subjects = items.result()
      val targets = values.result()
      subjects.indices.foreach { at =>
        builder.add(property, ItemId(subjects(at)), ItemId(targets(at)))
      }

  /** An answer may be off its count by one row for each this many counted. */
  private val RowsForOneOff = 1000L

  /** More bytes than the answer to a count takes. */
  private val LongestCount = 1024

  private val RowsHeader = "?i\t?v"

  /** The header and the number, plain or as a typed literal. */
  private val CountAnswer = """\?n\n(?:([0-9]{1,18})|"([0-9]{1,18})"\^\^<[^<>\s]*>)\n""".r

  /** Whether `answer`, which is no count, is the beginning of one. */
  private def isStart(answer: String): Boolean =
    val matcher = CountAnswer.pattern.matcher(answer)
    !matcher.matches() && matcher.hitEnd()

  private val EntityStart = "<http://www.wikidata.org/entity/"
  private val IriStart = "<"
  private val IriEnd = ">"
  private val BlankStart = "_:"

  /** The query of the set's rows, `?i` its items and `?v` their values. */
  private def rowsQuery(wanted: Wanted): String =
    wanted.scope match
      case Scope.TopicsOf(_) => select(wanted)
      case _                 => s"SELECT ?i ?v WHERE { ${pattern(wanted)} }"

  /** The query of the number of the set's rows. */
  private def countQuery(wanted: Wanted): String =
    val counted = wanted.scope match
      case Scope.TopicsOf(_) => s"{ ${select(wanted)} }"
      case _                 => pattern(wanted)
    s"SELECT (COUNT(*) AS ?n) WHERE { $counted }"

  /** The rows of a set whose pattern may match one of them more than once. */
  private def select(wanted: Wanted): String =
    s"SELECT DISTINCT ?i ?v WHERE { ${pattern(wanted)} }"

  private def pattern(wanted: Wanted): String =
    val statement = s"?i wdt:${wanted.property.text} ?v"
    wanted.scope match
      case Scope.Whole         => statement
      case Scope.PagesOf(wiki) =>
        s"?page schema:about ?i ; schema:isPartOf ${site(wiki)} . $statement"
      case Scope.TopicsOf(wiki) =>
        s"{ SELECT DISTINCT ?i WHERE { ?page schema:about ?c ; schema:isPartOf ${site(wiki)} . " +
          s"?c wdt:P301|wdt:P971|wdt:P4224 ?i } } $statement"

  private def site(wiki: String): String = s"<https://$wiki.org/>"

  private def itemOf(term: String): Option[ItemId] =
    if term.startsWith(EntityStart) then
      ItemId
        .parse(term.substring(EntityStart.length, term.length - IriEnd.length))
        .filter(Statements.holds)
    else None

  private def isTerm(cell: String): Boolean =
    (cell.startsWith(IriStart) && cell.endsWith(IriEnd)) || cell.startsWith(BlankStart)

  /** The rows of the answer in `in`, each given to `row` as it is read, and then their number. */
  private def table(property: Property, in: InputStream)(row: (String, String) => Unit): Long =
    val ending = LineEnding(in)
    val lines = BufferedReader(InputStreamReader(ending, UTF_8))
    val header = Option(lines.readLine()).getOrElse("")
    if header != RowsHeader then
      // Only the end of the answer cuts a line without ending it.
      if RowsHeader.startsWith(header) && !ending.ended then throw NotWhole("the header is cut")
      throw StatementsError(property, "not the header of the answer", false)

    @tailrec
    def rows(read: Long): Long =
      Option(lines.readLine()) match
        case None       => read
        case Some(line) =>
          line.split("\t", -1) match
            case Array(subject, value) if isTerm(subject) && isTerm(value) =>
              row(subject, value)
              rows(read + 1)
            case _ =>
              throw NotWhole(s"row ${(read + 1).toString} is not two terms")

    val read = rows(0)
    if !ending.ended then throw NotWhole("the last line is not ended")
    read

  /** `in`, which knows whether what has been read of it ends a line. */
  private final class LineEnding(source: InputStream) extends FilterInputStream(source):

    // The last byte read, or none yet.
    private var last = 0 // scalafix:ok DisableSyntax.var

    def ended: Boolean = last == '\n'

    override def read(): Int =
      val byte = super.read()
      if byte >= 0 then last = byte
      byte

    override def read(into: Array[Byte], from: Int, length: Int): Int =
      val count = super.read(into, from, length)
      if count > 0 then last = into(from + count - 1).toInt
      count
