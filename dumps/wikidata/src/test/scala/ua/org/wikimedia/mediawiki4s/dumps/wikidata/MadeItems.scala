package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.UTF_8

import ua.org.wikimedia.mediawiki4s.id.EntityId

/** Made-up entities as Wikidata's dump writes them, each a line. */
object MadeItems:

  def id(text: String): EntityId = EntityId.parse(text).get

  /** @param labels
    *   by language
    * @param pages
    *   by wiki
    */
  def item(
      id: String,
      labels: Map[String, String] = Map.empty,
      pages: Map[String, String] = Map.empty,
      more: String = ""
  ): String =
    s"""{"type":"item","id":"$id",${rest(labels, more)},"sitelinks":${links(pages)}}"""

  def property(id: String, datatype: String, labels: Map[String, String] = Map.empty): String =
    s"""{"type":"property","datatype":"$datatype","id":"$id",${rest(labels, "")}}"""

  private def rest(labels: Map[String, String], more: String): String =
    val described = labels.map((language, label) => language -> s"$label, made up")
    s""""labels":${terms(labels)},"descriptions":${terms(
        described
      )},"aliases":{},"claims":{$more}"""

  private def terms(texts: Map[String, String]): String =
    texts
      .map((code, text) => s""""$code":{"language":"$code","value":${ujson.write(text)}}""")
      .mkString("{", ",", "}")

  private def links(pages: Map[String, String]): String =
    pages
      .map((site, title) =>
        s""""$site":{"site":"$site","title":${ujson
            .write(title, escapeUnicode = true)},"badges":[]}"""
      )
      .mkString("{", ",", "}")

  /** The text of a dump of these lines. */
  def dump(lines: Seq[String]): Array[Byte] =
    val ended = if lines.isEmpty then "" else lines.mkString("", ",\n", "\n")
    s"[\n$ended]\n".getBytes(UTF_8)
