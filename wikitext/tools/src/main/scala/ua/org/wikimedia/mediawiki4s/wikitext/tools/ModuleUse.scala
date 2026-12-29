package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.util.Locale

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.{MarkupUse, Wikitext}

/** What the source of a Lua module says that it uses: of the wiki's markup what stands as a plain
  * string in a call of `callParserFunction`, `extensionTag` or `preprocess`, and the `libraries` of
  * extensions (`mw.wikibase`, `mw.ext.data`, `mw.smw`). Names that are made while it runs are not
  * found, so it is the least that the module uses.
  */
final case class ModuleUse(markup: MarkupUse, libraries: Set[String])

object ModuleUse:

  val Empty: ModuleUse = ModuleUse(MarkupUse.Empty, Set.empty)

  private val Quoted = """'(?:[^'\\\n]|\\.)*+'|"(?:[^"\\\n]|\\.)*+""""
  private val Long = """\[(=*)\[(?s:.*?)\]\1\]"""

  /** A comment, alone in its group, or a string, so that neither is looked for in the other. */
  private val CommentOrString =
    ("""(--\[(=*)\[(?s:.*?)\]\2\]|--[^\n]*)|""" + Quoted + "|" + Long.replace("1", "3")).r

  private val Opening = """\s*\(?\s*(?:\{\s*(?:(?:name|text)\s*=\s*)?)?"""
  private val Function =
    ("callParserFunction" + Opening + s"($Quoted)" +
      """(?:\s*,\s*(?:args\s*=\s*)?\{?\s*""" + s"($Quoted))?").r
  private val Tag = ("extensionTag" + Opening + s"($Quoted)").r
  private val Expanded = ("preprocess" + Opening + s"($Quoted|${Long.replace("1", "2")})").r
  private val Library = """(?<![\w.])mw\.(?:wikibase|smw|ext\.\w+)""".r

  def of(source: String, wiki: CountedWiki): ModuleUse =
    val code = CommentOrString.replaceAllIn(
      source,
      found => Regex.quoteReplacement(Option(found.group(1)).fold(found.matched)(_ => " "))
    )
    val withoutStrings = CommentOrString.replaceAllIn(code, "''")
    val calls = Function.findAllMatchIn(code).map(_.subgroups).collect { case List(name, first) =>
      called(name, Option(first))
    }
    val texts = calls ++ Expanded.findAllMatchIn(code).map(call => content(call.group(1)))
    val tags = Tag
      .findAllMatchIn(code)
      .map(call => content(call.group(1)).toLowerCase(Locale.ROOT))
      .filter(wiki.syntax.words.extensionTags)
    ModuleUse(
      texts
        .map(text => Wikitext.parse(text, wiki.syntax).markupUsed(wiki.switches))
        .foldLeft(MarkupUse(tags = tags.toSet))(_ ++ _),
      Library.findAllIn(withoutStrings).toSet
    )

  /** The call in wikitext of the function `name`, whose first argument is `first` when that is a
    * string too.
    */
  private def called(name: String, first: Option[String]): String =
    val whole = content(name)
    val argument = first.fold("")(content)
    if whole.contains(':') then s"{{$whole}}" else s"{{$whole:$argument}}"

  /** What stands between the quotes or the brackets. */
  private def content(string: String): String =
    if string.startsWith("[") then
      val bracket = string.indexOf('[', 1) + 1
      string.substring(bracket, string.length - bracket)
    else string.substring(1, string.length - 1)
