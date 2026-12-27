package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.PageTitle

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

/** MediaWiki's expansion of a page beside ours. */
final case class Compared(answer: Answer, ours: Expansion):

  /** Whether the page needs a function or a variable that is not here. */
  def waits: Boolean = ours.problems
    .map(_.kind)
    .exists:
      case _: (Problem.Kind.NoFunction | Problem.Kind.NoVariable) => true
      case _                                                      => false

  /** What is not the same, `None` when all is. */
  def difference: Option[String] =
    val here = (ours.text, ours.defaultSort.map(Marks.removed), ours.displayTitle)
    val theirs = (answer.expanded, answer.defaultSort.map(Marks.removed), answer.displayTitle)
    Option.unless(here == theirs):
      s"""${answer.page.id}: ${answer.page.text}
         |  pages:  ${answer.page.pages}
         |  ours:   $here
         |  theirs: $theirs
         |  ${ours.problems}""".stripMargin

object Compared:

  def of(answer: Answer, wiki: Answers): Compared =
    val page = answer.page
    val expander = Expander(wiki.site, page.source)
    Compared(answer, expander.expand(PageTitle(page.title), page.text, wiki.at))
