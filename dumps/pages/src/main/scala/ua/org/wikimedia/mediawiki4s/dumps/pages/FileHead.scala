package ua.org.wikimedia.mediawiki4s.dumps.pages

import ua.org.wikimedia.mediawiki4s.title.{NamespaceInfo, TitleCodec}

/** What stands at the top of a file, about the wiki.
  *
  * @param siteName
  *   the wiki's name
  * @param database
  *   its database's, such as `ukwiki`
  * @param generator
  *   the program that wrote the file
  * @param caseRule
  *   the wiki's general rule for a title's first letter
  * @param namespaces
  *   in the file's order. The file gives numbers, names and case rules; the canonical names of
  *   MediaWiki's own namespaces are added, and `subpages` and `content` are `false`, not known
  */
final case class FileHead(
    siteName: String,
    database: String,
    generator: String,
    caseRule: NamespaceInfo.Case,
    namespaces: Vector[NamespaceInfo]
):

  /** Reads the file's own titles. It knows no aliases of namespaces and no prefixes of other wikis,
    * so for links and names that a person typed, the wiki's own codec is the one to use.
    */
  lazy val titleCodec: TitleCodec = TitleCodec(namespaces)
