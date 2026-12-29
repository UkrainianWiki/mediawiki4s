package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8

import scala.io.Source
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers

/** A request and MediaWiki's answer to it, with the code of its error. */
final case class ApiCase(id: String, query: String, answer: ujson.Value, error: Option[String]):

  def params: Vector[(String, String)] = ApiCase.paramsOf(query)

/** A page that the wiki of the cases has. */
final case class SavedCase(title: String, text: String, page: Long, revision: Long)

/** What `scripts/wikitext-truth.sh api` wrote: a wiki, its pages and the requests. */
final case class ApiCases(wiki: Answers, pages: Vector[SavedCase], requests: Vector[ApiCase]):

  def apply(id: String): ApiCase = requests.find(_.id == id).get

  def of(kind: String): Vector[ApiCase] = requests.filter(_.id.startsWith(s"$kind-"))

object ApiCase:

  lazy val saved: ApiCases =
    val lines =
      Using.resource(getClass.getResourceAsStream("/api/answers.jsonl")): in =>
        Source.fromInputStream(in, UTF_8.name).getLines().toVector
    val pages = ujson.read(lines(1))("saved").arr.toVector
    ApiCases(
      Answers.read(lines.iterator.take(1)),
      pages.map(savedCase),
      lines.drop(2).map(line => one(ujson.read(line)))
    )

  private def savedCase(json: ujson.Value): SavedCase = SavedCase(
    json("title").str,
    json("text").str,
    json("pageid").num.toLong,
    json("revid").num.toLong
  )

  private def one(json: ujson.Value): ApiCase =
    ApiCase(json("id").str, json("query").str, json("answer"), json("error").strOpt)

  def paramsOf(query: String): Vector[(String, String)] =
    query
      .split("&")
      .toVector
      .map: pair =>
        val at = pair.indexOf('=')
        pair.take(at) -> URLDecoder.decode(pair.drop(at + 1), UTF_8)
