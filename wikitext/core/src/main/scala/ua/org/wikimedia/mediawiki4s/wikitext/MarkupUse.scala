package ua.org.wikimedia.mediawiki4s.wikitext

/** What a text uses of its wiki's markup, by the names that MediaWiki has for it, which are the
  * same on every wiki: the `tags` of extensions (`ref`), those made by `{{#tag:}}` too, the parser
  * `functions` (`if`, `lc`), the `variables` (`pagename`) and the `switches` (`notoc` for
  * `__NOTOC__`). [[Document.markupUsed]] tells it.
  */
final case class MarkupUse(
    tags: Set[String] = Set.empty,
    functions: Set[String] = Set.empty,
    variables: Set[String] = Set.empty,
    switches: Set[String] = Set.empty
):

  /** What this text or `other` uses. */
  def ++(other: MarkupUse): MarkupUse = MarkupUse(
    tags ++ other.tags,
    functions ++ other.functions,
    variables ++ other.variables,
    switches ++ other.switches
  )

  def isEmpty: Boolean = this == MarkupUse.Empty

object MarkupUse:

  /** Nothing used. */
  val Empty: MarkupUse = MarkupUse()

  /** What `document` uses; of switches those that `switches` finds. */
  private[wikitext] def of(document: Document, switches: SwitchWords): MarkupUse =
    val words = document.templates.flatMap(_.word)
    MarkupUse(
      tags = tagsIn(document) ++ words.flatMap(madeTag(_, document.syntax)),
      functions = words.collect { case CalledWord.Function(id, _) => id }.toSet,
      variables = words.collect { case CalledWord.Variable(id) => id }.toSet,
      switches = document.shownTexts.flatMap(switches.in(document.source, _)).toSet
    )

  private def tagsIn(document: Document): Set[String] =
    document.allWithoutLinks.collect { case tag: Node.Extension => tag.tag }.toSet

  /** The tag of the wiki that `{{#tag:name|…}}` makes, when its name is written there. */
  private def madeTag(word: CalledWord, syntax: WikiSyntax): Option[String] = word match
    case CalledWord.Function(TagFunction, Some(name)) =>
      Some(Stretch.lowerCase(name)).filter(syntax.words.extensionTags)
    case _ => None

  /** The function that makes a tag of its arguments. */
  private val TagFunction = "tag"
