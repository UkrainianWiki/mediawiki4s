package ua.org.wikimedia.mediawiki4s.apidocs

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

import scala.util.Try

import sttp.client4.*
import sttp.client4.testing.BackendStub
import sttp.client4.testing.ResponseStub
import sttp.model.MediaType
import sttp.monad.IdentityMonad
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.PagedCall
import ua.org.wikimedia.mediawiki4s.api.Pipeline
import ua.org.wikimedia.mediawiki4s.query.GeneratorModule
import ua.org.wikimedia.mediawiki4s.query.PropModule
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki

/** Runs a binding's value, built by reflection, through the call a typed snippet writes for it (or
  * any code over a `wiki`, `recorded`), on a backend that records each request's parameters (from
  * the query string and a form body, as the test kit's `ScriptedBackend` reads them) and answers
  * with an empty answer of every shape (or the caller's); a write runs under `dryRun`, its request
  * recorded from `onDryRun`.
  */
object BindingRuns:

  /** Where a binding's value stands in the call. */
  enum Place:
    case Prop, Generator, List, Call, Write

  /** What a run sent: each request's parameters in order (a dry-run write's too), and how the call
    * ended.
    */
  final case class Run(sent: Vector[Map[String, String]], outcome: Try[Any])

  private val FormType = MediaType.ApplicationXWwwFormUrlencoded.toString
  private val Example = "Example"

  /** An answer that ends a read after one request: no pages, no rows of `list`, no continuation. */
  private def emptyAnswer(list: String): String =
    ujson
      .Obj(
        "batchcomplete" -> true,
        "query" -> ujson.Obj("pages" -> ujson.Arr(), list -> ujson.Arr())
      )
      .render()

  /** Runs `value`, the binding's value for module `name` at `place`. */
  def run(place: Place, name: String, value: AnyRef): Run =
    recorded(place == Place.Write, _ => emptyAnswer(name)) { wiki =>
      place match
        case Place.Prop =>
          // The name of a prop module is a singleton type; the row is not read.
          val module = value.asInstanceOf[PropModule["example", Any, Any]]
          wiki.query.titles(Seq(PageTitle(Example))).prop(module).pages.all
        case Place.Generator =>
          wiki.query.generator(value.asInstanceOf[GeneratorModule]).pages.all
        case Place.List               => wiki.pager(value.asInstanceOf[PagedCall[Any]]).all
        case Place.Call | Place.Write => wiki.call(value.asInstanceOf[ApiCall[Any]])
    }

  /** Runs `body` on a wiki whose backend records each request's parameters and answers it with
    * `answer` of them; under `dryRun` a write is recorded from `onDryRun` and not sent.
    */
  def recorded(dryRun: Boolean, answer: Map[String, String] => String)(
      body: Wiki[Identity] => Any
  ): Run =
    val log = AtomicReference(Vector.empty[Map[String, String]])
    def record(params: Map[String, String]): Unit = log.updateAndGet(_ :+ params): Unit
    val backend = BackendStub[Identity](IdentityMonad).whenAnyRequest.thenRespondF {
      (request: GenericRequest[?, ?]) =>
        val params = paramsOf(request)
        record(params)
        ResponseStub.adjust(answer(params))
    }
    val config = TestWiki.config.copy(
      dryRun = dryRun,
      onDryRun = request => record(dryRunParams(request))
    )
    val outcome = Try(body(Wiki(config, backend)))
    Run(log.get, outcome)

  private def dryRunParams(request: ApiRequest): Map[String, String] =
    (("action" -> request.action) +: request.params.map((name, value) =>
      name -> Pipeline.encodeValue(value)
    )).toMap

  private def paramsOf(request: GenericRequest[?, ?]): Map[String, String] =
    val body = request.body match
      case StringBody(text, encoding, _)
          if request.contentType.exists(_.toLowerCase(Locale.ROOT).startsWith(FormType)) =>
        val charset = Charset.forName(encoding)
        text.split('&').toVector.filter(_.nonEmpty).map { pair =>
          pair.indexOf('=') match
            case -1 => URLDecoder.decode(pair, charset) -> ""
            case at =>
              URLDecoder
                .decode(pair.take(at), charset) -> URLDecoder.decode(pair.drop(at + 1), charset)
        }
      case _ => Vector.empty
    (request.uri.params.toSeq ++ body).toMap
