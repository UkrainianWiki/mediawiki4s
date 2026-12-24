package ua.org.wikimedia.mediawiki4s.bots

import sttp.client4.*
import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.WikiConfig

/** A wiki the bot works on: an id of its own and the API endpoint. */
final case class Site(id: String, endpoint: Uri)

object Site:

  /** A Wikimedia wiki at `url` (such as `https://xx.wikipedia.org`), whose API is at `/w/api.php`.
    */
  def wikimedia(id: String, url: String): Site =
    Site(id, uri"${url.stripSuffix("/") + "/w/api.php"}")

  /** The Wikimedia wiki of `id`, `{language}.{project}` (such as `xx.wikipedia`) or a project's own
    * (`commons.wikimedia`, `www.wikidata`), at `https://{id}.org`.
    */
  def wikimediaWiki(id: String): Site = wikimedia(id, s"https://$id.org")

  /** Whether the host is a Wikimedia domain or a subdomain of one. */
  def isWikimediaHost(host: String): Boolean = WikiConfig.isWikimediaHost(host)
