package ua.org.wikimedia.mediawiki4s.cli.mwx

import sttp.client4.UriContext
import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** The reads of the specs: on the endpoint `example.org` resolves to, anonymous unless said. */
private[mwx] object TestReads:

  /** The endpoint of `--wiki example.org`. */
  val Endpoint: Uri = uri"https://example.org/w/api.php"

  /** `request` read anonymously on [[Endpoint]] in `mode`, with `secrets` named secret. */
  def anonymous(request: ApiRequest, mode: RowMode, secrets: Set[String]): ResumeToken.Read =
    ResumeToken.Read(request, mode, secrets, Endpoint, None)

  /** `request` read on [[Endpoint]] in `mode` as `credentials` log in. */
  def as(request: ApiRequest, mode: RowMode, credentials: Credentials): ResumeToken.Read =
    ResumeToken.Read(request, mode, Set.empty, Endpoint, Some(credentials))
