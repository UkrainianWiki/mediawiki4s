package ua.org.wikimedia.mediawiki4s.cli.mwx

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** Where a stopped read goes on: the `continue` object of the request whose answer was being read
  * (`{}` for the first request) and how many of that answer's rows were already given, so a resume
  * asks that answer again and skips them.
  *
  * @param continue
  *   the continuation's keys, each with its value as a string
  * @param skip
  *   the rows of the answer already given, at least 0
  */
private[mediawiki4s] final case class ResumeToken(continue: ujson.Obj, skip: Int):

  /** The token as compact JSON, `{"continue":{…},"skip":k}`, which [[ResumeToken.decode]] reads. */
  def encode: String =
    ujson.write(ujson.Obj(ResumeToken.ContinueKey -> continue, ResumeToken.SkipKey -> skip))

  /** The continuation the request is asked with: none for `{}`, the request as given. */
  private[mwx] def continuation: Option[Continuation] =
    Option.when(continue.value.nonEmpty)(
      Continuation(continue.value.iterator.map((key, value) => key -> value.str).toMap)
    )

private[mediawiki4s] object ResumeToken:

  private val ContinueKey = "continue"
  private val SkipKey = "skip"

  private val Unreadable =
    UsageError("--resume takes the token a read printed, in its quotes: it is not JSON")
  private val NotAToken = UsageError(
    """--resume takes the token a read printed: {"continue":{…},"skip":n}, nothing else"""
  )
  private val BadContinue =
    UsageError("the resume token's continue must be an object of strings, as a read prints it")
  private val SecretKey = UsageError(
    "the resume token's continue names a parameter that holds a secret: a read never prints one"
  )
  private val BadSkip =
    UsageError("the resume token's skip must be a whole number of rows, 0 or more")

  /** The token of a request asked with `continuation` (none: the first request), `skip` rows of its
    * answer given; the keys in order, so one position always prints as one token.
    */
  private[mwx] def at(continuation: Option[Continuation], skip: Int): ResumeToken =
    val keys =
      continuation.fold(Map.empty[String, String])(_.params).toVector.sortBy((key, _) => key)
    ResumeToken(ujson.Obj.from(keys.map((key, value) => key -> ujson.Str(value))), skip)

  /** The token `text` holds; a usage error that never shows the text when it is not one. */
  def decode(text: String): Either[UsageError, ResumeToken] =
    for
      value <- Try(ujson.read(text)).toOption.toRight(Unreadable)
      fields <- value.objOpt.filter(_.keySet == Set(ContinueKey, SkipKey)).toRight(NotAToken)
      continue <- fields(ContinueKey) match
        case keys: ujson.Obj if keys.value.keys.exists(ApiRequest.isSecret)  => Left(SecretKey)
        case keys: ujson.Obj if keys.value.values.forall(_.strOpt.isDefined) => Right(keys)
        case _                                                               => Left(BadContinue)
      skip <- fields(SkipKey).numOpt
        .filter(n => n >= 0 && n.isWhole && n <= Int.MaxValue)
        .map(_.toInt)
        .toRight(BadSkip)
    yield ResumeToken(continue, skip)
