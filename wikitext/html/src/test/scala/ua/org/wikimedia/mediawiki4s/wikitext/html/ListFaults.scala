package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.Matcher.quoteReplacement

import ua.org.wikimedia.mediawiki4s.wikitext.{Document, ListItem, Span, WikiList}

/** What is wrong with the places and the source of the lists of `page`, which their words do not
  * tell.
  */
final class ListFaults(page: Document):

  private val source = page.source
  private val categories = page.categories.map(_.node.span)

  /** The lists with those under their items, without taking stack for the depth. */
  private def all: Vector[WikiList] =
    Iterator
      .iterate(page.lists)(_.flatMap(_.items).flatMap(_.lists))
      .takeWhile(_.nonEmpty)
      .toVector
      .flatten

  /** Of how many items the text could be compared with the words. */
  def compared: Int = all.flatMap(_.items).count(plain(_).isDefined)

  def found: Vector[String] = all.flatMap(list => ofList(list) ++ list.items.flatMap(ofItem))

  private def ofList(list: WikiList): Option[String] =
    val spans = list.items.map(_.span)
    val isOrdered = spans.zip(spans.drop(1)).forall((one, next) => one.end <= next.start)
    val hasItsEnds =
      if list.isHtml then
        spans.forall(isIn(_, list.span)) && HtmlList.findPrefixOf(list.span.in(source)).isDefined
      else
        spans.headOption.map(_.start).contains(list.span.start) &&
        (spans.lastOption.map(_.end).contains(list.span.end) || endsInAnother(list))
    Option.unless(isOrdered && hasItsEnds)(
      s"the list ${shown(list.span)} is not from its first item to its last"
    )

  /** Whether `list` goes on to the end of a list or a table that stands right in it. */
  private def endsInAnother(list: WikiList): Boolean =
    (page.lists.filterNot(_ eq list).map(_.span) ++ page.tables.map(_.span))
      .exists(one => isIn(one, list.span) && one.end == list.span.end)

  private def isIn(part: Span, whole: Span) = part.start >= whole.start && part.end <= whole.end

  private def ofItem(item: ListItem): Vector[String] =
    val content = item.content
    val under = item.lists.map(_.span)
    val last = (content.end +: under.map(_.end)).max
    val begun = HtmlItem.findPrefixOf(item.span.in(source))
    Vector(
      "does not begin with a mark or a tag" ->
        (begun.isDefined || "*#:;".contains(source.charAt(item.span.start))),
      "has its text before its mark" -> (content.start > item.span.start),
      "does not end with what it holds" ->
        (item.span.end == last || (begun.isDefined &&
          HtmlEnd.findFirstIn(Span(last, item.span.end).in(source)).isDefined)),
      "has its text among its lists" -> (isBehindMarks(item) || under.forall(one =>
        one.start >= content.end || isIn(one, content)
      )),
      "has lists that overlap" ->
        under.zip(under.drop(1)).forall((one, next) => one.end <= next.start),
      "ends in a blank" ->
        (content.start == content.end || !" \t\n\r".contains(source.charAt(content.end - 1))),
      "ends in a category" -> !categories.exists(one =>
        content.start <= one.start && one.end == content.end
      ),
      s"has other words than its text: «${item.words}»" -> plain(item).forall(_ == item.words)
    ).collect { case (fault, false) => s"the item ${shown(item.span)} $fault" }

  /** Whether `item` is the definition of `;; a : b` or `;* : b`: the second mark, which begins the
    * list under it, stands before its `:`.
    */
  private def isBehindMarks(item: ListItem): Boolean =
    item.lists.exists: list =>
      val between = source.slice(list.span.start, item.span.start)
      between.nonEmpty && !between.contains('\n')

  /** The text of `item` as a reader sees it, if nothing but links and marks for bold is in it. */
  private def plain(item: ListItem): Option[String] =
    val written = categories
      .filter(item.content.start <= _.start)
      .filter(_.end <= item.content.end)
      .map(_.in(source))
      .foldLeft(item.text)(_.replace(_, ""))
    val seen = Link
      .replaceAllIn(
        written,
        link => quoteReplacement(Option(link.group(2)).getOrElse(link.group(1)))
      )
      .replaceAll("'{2,3}", "")
      .replaceAll("[ \n]+", " ")
      .trim
    Option.unless(Markup.findFirstIn(seen).isDefined)(seen)

  private def shown(span: Span): String =
    s"«${span.in(source).take(80).replace("\n", "⏎")}»"

  /** Comments, which may stand in the name of a tag. */
  private val Gone = "(?:<!--.*?-->)*"
  private val HtmlList = s"(?i)<$Gone[uod]${Gone}l\\b".r
  private val HtmlItem = s"(?i)<$Gone(?:l${Gone}i|d$Gone[td])\\b[^<>]*>".r

  /** What may stand between the last text and the end: blanks, what is not shown, other ends. */
  private val HtmlEnd = "(?i)</(?:li|dt|dd)\\s*>$|/>$".r

  private val Link = """\[\[([^\[\]|{}<>:&%']+)(?:\|([^\[\]|{}<>']+))?\]\]""".r
  private val Markup = """[<>{}\[\]'&|_\t\r\u00a0*#:;=-]|//""".r
