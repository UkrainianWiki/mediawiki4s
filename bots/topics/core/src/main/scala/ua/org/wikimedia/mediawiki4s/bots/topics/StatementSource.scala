package ua.org.wikimedia.mediawiki4s.bots.topics

import java.io.{BufferedReader, FilterInputStream, IOException, InputStream, InputStreamReader}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate

import scala.annotation.tailrec

import sttp.client4.*
import sttp.model.Uri.{QuerySegment, QuerySegmentEncoding}
import sttp.model.{HeaderNames, Uri}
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
final case class Wanted(property: Property, scope: Scope)

/** Why the statements with `property` could not be fetched: what was wrong, in numbers, never the
  * text of an answer.
  */
final case class StatementsError(property: Property, reason: String)
    extends RuntimeException(s"${property.text}: $reason")

/** Statements from a SPARQL query service at `endpoint`, asked one query after another, as GETs
  * through `http`, which tries a busy server again ([[dumps.Http]]). For Wikidata's service `http`
  * must send over [[FreshConnections]].
  *
  * The service may cut a long answer and still say 200 (seen on 24 December 2026), so each set of
  * statements is counted first and the answer is taken only when it is whole: its header, then a
  * line of two terms for each row, the last one ended, with as many rows as counted, one in a
  * thousand more or fewer, since the data changes between the two requests. The check holds the
  * answer against the service's own count, so it cannot find what both leave out.
  */
final class StatementSource(http: Http, endpoint: Uri):
  import StatementSource.*

  /** The statements of `wanted`, as they are `today`; a statement of two sets is held once.
    *
    * Fails with a [[StatementsError]] at the first set that cannot be fetched whole, and then gives
    * nothing. A statement whose subject or value is no item is counted, not held.
    */
  def fetch(wanted: Vector[Wanted], today: LocalDate): Statements =
    val builder = Statements.builder(today)
    wanted.foreach(add(builder, _))
    builder.result()

  /** Adds the statements of one set to `builder`, having counted them. */
  private def add(builder: Statements.Builder, wanted: Wanted): Unit =
    val property = wanted.property
    val counted = count(property, countQuery(wanted))
    val sent = ask(property, rowsQuery(wanted)) { in =>
      table(property, in) { (subject, value) =>
        for
          item <- itemOf(subject)
          target <- itemOf(value)
        do builder.add(property, item, target)
      }
    }
    if math.abs(sent - counted) > counted / RowsForOneOff then
      throw StatementsError(property, s"${sent.toString} rows, ${counted.toString} counted")

  private def count(property: Property, query: String): Long =
    val answer = ask(property, query)(in => String(in.readNBytes(LongestCount), UTF_8))
    answer match
      case CountAnswer(plain, typed) => Option(plain).getOrElse(typed).toLong
      case _ => throw StatementsError(property, "the count's answer is not a number")

  /** What `read` makes of the answer to `query`, given its body as it arrives. */
  private def ask[A](property: Property, query: String)(read: InputStream => A): A =
    val response =
      try http.stream(addressOf(query), Headers)(read)
      catch
        case e @ (_: SttpClientException | _: IOException) if !Http.interrupted(e) =>
          throw StatementsError(property, s"the connection failed (${e.getClass.getSimpleName})")
    response.body.getOrElse(
      throw StatementsError(property, s"the service answered ${response.code.code.toString}")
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

  /** What a rule may ask of `wiki`'s categories and articles ([[Property.Rules]]). */
  def forRules(wiki: String): Vector[Wanted] =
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

  /** The statements of `wiki`'s pages with those of `properties` that [[forRules]] does not give.
    */
  def forTopics(wiki: String, properties: Set[Property]): Vector[Wanted] =
    (properties -- Property.Rules).toVector.sorted.map(Wanted(_, Scope.PagesOf(wiki)))

  private val Headers = Map(HeaderNames.Accept -> "text/tab-separated-values")

  /** An answer may be off its count by one row for each this many counted. */
  private val RowsForOneOff = 1000L

  /** More bytes than the answer to a count takes. */
  private val LongestCount = 1024

  private val RowsHeader = "?i\t?v"

  /** The header and the number, plain or as a typed literal. */
  private val CountAnswer = """\?n\n(?:([0-9]{1,18})|"([0-9]{1,18})"\^\^<[^<>\s]*>)\n""".r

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
    if !Option(lines.readLine()).contains(RowsHeader) then
      throw StatementsError(property, "not the header of the answer")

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
              throw StatementsError(property, s"row ${(read + 1).toString} is not two terms")

    val read = rows(0)
    if !ending.ended then throw StatementsError(property, "the last line is not ended")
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
