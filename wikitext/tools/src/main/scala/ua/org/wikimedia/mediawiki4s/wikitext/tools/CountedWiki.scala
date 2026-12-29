package ua.org.wikimedia.mediawiki4s.wikitext.tools

import ua.org.wikimedia.mediawiki4s.modules
import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

/** What the count asks of a wiki.
  *
  * @param switches
  *   the names of its switches (`notoc`)
  * @param counted
  *   the namespaces whose pages are counted: those of its content, on a Wikisource without the
  *   scanned pages and the indexes of works
  * @param scans
  *   the namespace of the scanned pages, on a Wikisource
  */
final case class CountedWiki(
    syntax: WikiSyntax,
    switches: Set[String],
    counted: Set[Namespace],
    scans: Option[Namespace]
)

object CountedWiki:

  /** Reads the answer that `parser-features/siteinfo` keeps of a wiki. */
  def read(answer: ujson.Value): CountedWiki =
    val query = answer("query")
    val spaces = query("namespaces").obj.values.toVector
    val proofread = query.obj
      .get("proofreadnamespaces")
      .fold(Map.empty[String, Namespace])(_.obj.view.mapValues(idOf).toMap)
    CountedWiki(
      WikiSyntax.of(
        TitleCodec(spaces.map(named)),
        modules.SiteInfo.readMarkupWords(ujson.Obj(query.obj))
      ),
      query("doubleunderscores").arr.map(_.str).toSet,
      spaces.filter(_("content").bool).map(idOf).toSet -- proofread.values,
      proofread.get("page")
    )

  private def idOf(space: ujson.Value): Namespace = Namespace(space("id").num.toInt)

  private def named(space: ujson.Value): NamespaceInfo = NamespaceInfo(
    idOf(space),
    space("name").str,
    space.obj.get("canonical").map(_.str),
    if space("case").str == "case-sensitive" then NamespaceInfo.Case.CaseSensitive
    else NamespaceInfo.Case.FirstLetter,
    content = space("content").bool,
    subpages = space("subpages").bool
  )
