package ua.org.wikimedia.mediawiki4s.api

import ua.org.wikimedia.mediawiki4s.{ApiMessage, DecodeError}

/** Every key of the response's top-level `continue` object, fed back unchanged. One that a pager of
  * a `Wiki` hands out also holds the address of the wiki, under the key `mediawiki4s-wiki`, which
  * is never sent: it resumes on any `Wiki` of that address, however it is spelled, and another
  * refuses it. One without the key, as the server's own object in [[ApiResponse.continuation]], is
  * taken unchecked.
  */
opaque type Continuation = Map[String, String]

object Continuation:
  def apply(params: Map[String, String]): Continuation = params

  /** Strings as they are, anything else as ujson writes it. */
  private[mediawiki4s] def fromJson(value: ujson.Value): Continuation =
    value.obj.iterator.map { case (key, v) =>
      key -> (v match
        case ujson.Str(s) => s
        case other        => ujson.write(other))
    }.toMap

  /** What the library's own keys start with: the wiki's address ([[WikiMark.Key]]) and the place in
    * a page set (`query.QueryRun.ChunkKey`).
    */
  private val OwnPrefix = "mediawiki4s-"

  extension (c: Continuation)
    def params: Map[String, String] = c

    /** The server's keys alone, which a request may carry. */
    private[mediawiki4s] def sent: Map[String, String] =
      c.filterNot((key, _) => key.startsWith(OwnPrefix))

final case class ApiResponse(
    body: ujson.Value,
    warnings: List[ApiMessage],
    continuation: Option[Continuation],
    batchComplete: Boolean
):

  /** Whether this is the answer a `WikiConfig.dryRun` gives to a write it did not send, rather than
    * an answer of the server. A typed write checks it before it decodes the response.
    */
  def isDryRun: Boolean = body.objOpt.exists(_.contains(Pipeline.DryRunKey))

  /** Where a pager goes on from this response: [[continuation]], the `continue` object; without it
    * the older `query-continue` when it holds one module, whose keys are then the whole position.
    * MediaWiki writes `query-continue` for `action=query` only on `rawcontinue`, which the library
    * never sends, but a module may still write it by hand (SiteMatrix's `action=sitematrix`). A
    * `query-continue` of several modules (`rawcontinue` with a generator and props, where the
    * client must hold the generator's position until the props are done) fails with [[DecodeError]]
    * rather than be followed wrongly or not at all: send the query without `rawcontinue`.
    */
  private[mediawiki4s] def next: Either[DecodeError, Option[Continuation]] =
    continuation match
      case Some(modern) => Right(Some(modern))
      case None         =>
        body.objOpt.flatMap(_.get(ApiResponse.LegacyContinue)) match
          case None                                          => Right(None)
          case Some(ujson.Obj(modules)) if modules.isEmpty   => Right(None)
          case Some(ujson.Obj(modules)) if modules.size == 1 =>
            modules.head match
              case (_, position: ujson.Obj) => Right(Some(Continuation.fromJson(position)))
              case (module, other)          =>
                Left(
                  ApiResponse.legacyError(
                    s"$module is not an object: ${ApiResponse.shown(other)}"
                  )
                )
          case Some(ujson.Obj(modules)) =>
            Left(
              ApiResponse.legacyError(
                s"it holds several modules (${modules.keys.mkString(", ")}), which the pager cannot " +
                  "follow: send the query without rawcontinue"
              )
            )
          case Some(other) =>
            Left(
              ApiResponse.legacyError(s"not an object: ${ApiResponse.shown(other)}")
            )

object ApiResponse:

  /** How much of a value an error shows. */
  private val Shown = 200

  /** A value as an error message shows it: its JSON, cut to 200 characters. */
  private[mediawiki4s] def shown(value: ujson.Value): String = value.toString.take(Shown)

  /** The key of the older continuation, from before MediaWiki 1.26. */
  private[mediawiki4s] val LegacyContinue = "query-continue"

  private def legacyError(why: String): DecodeError =
    DecodeError(s"$LegacyContinue: $why", new IllegalArgumentException(why))
