package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.Escapes

/** Expands pages of the wiki of the saved answers. */
object Expanding:

  val site: ExpansionSite = Answers.saved.site

  val Page: PageTitle = PageTitle("ExampleWiki:Зразок сторінки/Частина один")

  /** Templates by their names. */
  def templates(texts: (String, String)*): PageSource =
    PageSource.of(texts.map((name, text) => PageTitle(s"Шаблон:$name") -> text).toMap)

  def expand(text: String, source: PageSource): Expansion =
    Expander(site, source).expand(Page, text, Answers.saved.at)

  def expand(text: String): Expansion = expand(text, templates())

  def expand(text: String, source: PageSource, limits: Limits): Expansion =
    Expander(site, source, limits).expand(Page, text, Answers.saved.at)

/** MediaWiki's expansion of a page beside ours, but for what `alike` makes the same in both. */
final case class Compared(answer: Answer, ours: Expansion, alike: String => String):

  /** Whether the page needs a function or a variable that is not here. */
  def waits: Boolean = ours.problems
    .map(_.kind)
    .exists:
      case _: (Problem.Kind.NoFunction | Problem.Kind.NoVariable | Problem.Kind.NoLanguage) => true
      case _                                                                                => false

  /** MediaWiki's text. A tag that `#tag:nowiki` was given stays a mark in it: when all around such
    * marks is the same, the text is ours.
    */
  private def expanded: String =
    val around = answer.expanded.split(MarkOfTruth, -1).toVector.map(Pattern.quote)
    val tags = MarkOfTruth.r
      .findAllMatchIn(answer.expanded)
      .map(mark => tagCalled(Pattern.quote(mark.group(1))))
      .toVector
    val isOurs = tags.nonEmpty &&
      around.zipAll(tags, "", "").map(_ + _).mkString("(?s)", "", "").r.matches(ours.text)
    if isOurs then ours.text else answer.expanded

  /** One tag called `name`, to its end when it has one. */
  private def tagCalled(name: String): String =
    s"<$name\\b(?:[^>]*/>|[^>]*+>(?:(?!</?$name\\b).)*+(?:</$name\\s*+>)?)"

  private def MarkOfTruth = "\u007f'\"`UNIQ--([^\u007f]*?)-[0-9A-F]{8}-QINU`\"'\u007f"

  /** MediaWiki shows its mark of a tag where a text with one is written as codes, as in the notice
    * of a second sort key; we show nothing. Which characters are codes goes by what stands around
    * them, so such a page is compared with all of them read.
    */
  private val showsMarks =
    (Vector(answer.expanded) ++ answer.defaultSort).exists(ShownMark.findFirstIn(_).isDefined)

  private def ShownMark = "(?i)\u007f&[^`\u007f]*`UNIQ-[^`]*-QINU`[^`\u007f]*\u007f".r

  private def readable(text: String): String =
    if showsMarks then
      Iterator
        .iterate(text)(written => Escapes.referencesDecoded(ShownMark.replaceAllIn(written, "")))
        .drop(Compared.MostEscaped)
        .next()
    else text

  /** What is not the same, `None` when all is. */
  def difference: Option[String] =
    def seen(
        text: String,
        sort: Option[String],
        title: Option[String],
        coordinates: Option[SavedCoordinates]
    ) = (alike(readable(text)), sort.map(key => readable(Marks.removed(key))), title, coordinates)
    val places = answer.coordinates.map: saved =>
      SavedCoordinates(ours.coordinates.take(saved.first.size), ours.coordinates.size)
    val here = seen(ours.text, ours.defaultSort, ours.displayTitle, places)
    val theirs = seen(expanded, answer.defaultSort, answer.displayTitle, answer.coordinates)
    Option.unless(here == theirs):
      s"""${answer.page.id}: ${answer.page.text}
         |  pages:  ${answer.page.pages}
         |  ours:   $here
         |  theirs: $theirs
         |  ${ours.problems}""".stripMargin

object Compared:

  /** How often a text of the random pages is written as codes at most. */
  private val MostEscaped = 5

  def of(answer: Answer, wiki: Answers): Compared = of(answer, wiki, Scripting.None)

  def of(answer: Answer, wiki: Answers, scripting: Scripting): Compared =
    val page = answer.page
    val expander = Expander(wiki.site, page.source, Limits.Default, scripting)
    val made = expander.expand(PageTitle(page.title), page.text, wiki.at, page.state)
    Compared(answer, made, identity)
