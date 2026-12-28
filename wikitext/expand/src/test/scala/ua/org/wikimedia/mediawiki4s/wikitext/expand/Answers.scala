package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Instant, LocalDateTime, ZoneId, ZoneOffset}
import java.time.format.DateTimeFormatter

import scala.collection.immutable.VectorMap
import scala.io.Source
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.modules
import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

/** A page and what MediaWiki 1.47 made of it. */
final case class Answer(
    page: PageCase,
    expanded: String,
    defaultSort: Option[String],
    displayTitle: Option[String]
)

/** What `scripts/wikitext-truth.sh` wrote: the wiki, the time of its expansions, and the pages. */
final case class Answers(site: ExpansionSite, at: Instant, pages: Vector[Answer])

object Answers:

  /** Those of the Ukrainian wiki. */
  lazy val saved: Answers = savedIn("/expansions/mediawiki-1.47.jsonl")

  /** Those of the English one. */
  lazy val savedInEnglish: Answers = savedIn("/expansions/mediawiki-1.47-en.jsonl")

  def savedIn(file: String): Answers =
    Using.resource(getClass.getResourceAsStream(file)): in =>
      read(Source.fromInputStream(in, UTF_8.name).getLines())

  def read(lines: Iterator[String]): Answers =
    val wiki = ujson.read(lines.next()).obj
    val at = LocalDateTime
      .parse(wiki("time").str, DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
      .toInstant(ZoneOffset.UTC)
    Answers(siteOf(wiki), at, lines.map(answer).toVector)

  private def siteOf(wiki: collection.Map[String, ujson.Value]): ExpansionSite =
    val query = ujson.Obj.from(wiki("query").obj)
    query.obj("extensions") = ujson.Arr()
    val site = modules.SiteInfo.read(query)
    ExpansionSite(
      site.general,
      WikiSyntax.of(TitleCodec(site), modules.SiteInfo.readMarkupWords(query)),
      wiki("messages").obj.view.mapValues(_.str).toMap,
      ZoneId.of(wiki("zone").str)
    )

  private def answer(line: String): Answer =
    val json = ujson.read(line).obj
    Answer(
      PageCase(
        json("id").str,
        json("title").str,
        json("text").str,
        VectorMap.from(json("pages").obj.view.mapValues(_.str))
      ),
      json("expanded").str,
      json("defaultSort").strOpt,
      json("displayTitle").strOpt
    )
