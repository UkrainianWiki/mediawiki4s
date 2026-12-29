package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.util.concurrent.ConcurrentLinkedQueue

import scala.concurrent.duration.*
import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.wikitext.api.{ApiAnswer, WikitextApi}

/** Answers every request as `made` does, and keeps what it was asked. */
class RecordedWiki(made: Vector[(String, String)] => ApiAnswer) extends AskedWiki:

  private val asked = ConcurrentLinkedQueue[Vector[(String, String)]]()

  def requests: Vector[Vector[(String, String)]] = asked.asScala.toVector

  def answer(params: Vector[(String, String)], until: Deadline): ApiAnswer =
    asked.add(params): Unit
    made(params)

object RecordedWiki:
  def of(json: String, code: Option[String] = None): RecordedWiki =
    RecordedWiki(_ => ApiAnswer(ujson.Obj(ujson.read(json).obj), code, Vector.empty))

  /** The pages of `api` as the server has them. */
  def ofApi(api: WikitextApi): Answers = new Answers:
    export api.refusal
    def answer(params: Vector[(String, String)], until: Deadline): ApiAnswer = api.answer(params)

  extension (answers: Answers)
    def answered(params: Vector[(String, String)]): ApiAnswer =
      answers.answer(params, 1.minute.fromNow)
