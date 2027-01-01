package ua.org.wikimedia.mediawiki4s.dumps

import java.io.InputStream

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, SiteInfo, TitleCodec}

/** The file of a run's `namespaces` job (`{db}-{date}-siteinfo-namespaces.json.gz`): the answer of
  * `meta=siteinfo` with the wiki's namespaces and their aliases as the run made it, in the API's
  * older JSON form (a name under `*`, `namespaces` keyed by id, a flag present as `""`), the object
  * under `query`. It gives the run's own [[TitleCodec]], so the titles of its tables are written
  * with the names the wiki had then, without asking the wiki.
  */
private[dumps] object SiteInfoFile:

  /** The codec of the namespaces and aliases in `in`, unpacked. What has another shape fails as
    * [[DumpError.Damaged]], which names `source` and never quotes the text.
    */
  def read(in: InputStream, source: String): TitleCodec =
    def damaged(what: String): Nothing = throw DumpError.Damaged(s"$source: $what")

    def number(value: Option[ujson.Value], what: String): Namespace =
      value
        .flatMap(_.numOpt)
        .filter(n => n.isWhole && n >= Int.MinValue && n <= Int.MaxValue)
        .map(n => Namespace(n.toInt))
        .getOrElse(damaged(s"$what has no id"))

    def text(value: Option[ujson.Value], what: String): String =
      value.flatMap(_.strOpt).getOrElse(damaged(s"$what has no $NameKey"))

    def namespace(key: String, value: ujson.Value): NamespaceInfo =
      val what = s"the namespace $key"
      val fields = value.objOpt.getOrElse(damaged(s"$what is not an object"))
      NamespaceInfo(
        number(fields.get("id"), what),
        text(fields.get(NameKey), what),
        fields.get("canonical").flatMap(_.strOpt),
        NamespaceInfo.Case.fromWire(
          fields.get("case").flatMap(_.strOpt).getOrElse(damaged(s"$what has no case"))
        ),
        fields.contains("subpages"),
        fields.contains("content")
      )

    def alias(index: Int, value: ujson.Value): SiteInfo.NamespaceAlias =
      val what = s"the alias $index"
      val fields = value.objOpt.getOrElse(damaged(s"$what is not an object"))
      SiteInfo.NamespaceAlias(number(fields.get("id"), what), text(fields.get(NameKey), what))

    val json =
      try ujson.read(in)
      catch
        case e: DumpError => throw e
        case NonFatal(_)  => damaged("not JSON")
    val query = json.objOpt
      .flatMap(_.get("query"))
      .flatMap(_.objOpt)
      .getOrElse(damaged("no query object"))
    val namespaces = query
      .get("namespaces")
      .flatMap(_.objOpt)
      .getOrElse(damaged("no namespaces object"))
      .map(namespace)
      .toVector
    val aliases = query
      .get("namespacealiases")
      .fold(Vector.empty[ujson.Value])(
        _.arrOpt.getOrElse(damaged("no namespacealiases array")).toVector
      )
      .zipWithIndex
      .map((value, index) => alias(index, value))
    val language = query.get("general").flatMap(_.objOpt).flatMap(_.get("lang")).flatMap(_.strOpt)
    val codec = TitleCodec(namespaces, aliases)
    language.fold(codec)(codec.forLanguage)

  /** The file's name after the run's prefix, without its suffix, as a [[TableDump]] names it. */
  val Name: String = "siteinfo-namespaces"

  /** What follows [[Name]] in the file's name. */
  val Suffix: String = ".json.gz"

  /** The key of a name in the older JSON form. */
  private val NameKey = "*"
