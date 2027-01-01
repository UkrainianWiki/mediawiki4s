package ua.org.wikimedia.mediawiki4s.cache

import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.model.Header
import sttp.shared.Identity

/** `under`, whose answers are JSON unless they say otherwise, as a wiki's are, so that only the
  * rules keep one from being kept.
  */
final class JsonAnswers(under: Backend[Identity]) extends Backend[Identity]:
  export under.{close, monad}
  def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
    val answer = under.send(request)
    if answer.contentType.isDefined then answer
    else answer.copy(headers = answer.headers :+ Header("Content-Type", "application/json"))
