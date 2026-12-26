package ua.org.wikimedia.mediawiki4s.wikitext

import scala.util.{Random, Try}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** Sets made-up values in made-up pages and removes parameters from them, pages and values both
  * full of marks that do not match, and reads the pages again.
  */
class EditPropertySpec extends AnyFlatSpec with Matchers:

  private val Pages = 5_000
  private val Seed = 20261226L

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private def parse(source: String): Document = Wikitext.parse(source, syntax)

  /** What pages and values are made of, besides calls. */
  private val pieces = Vector(
    "x",
    "y z",
    " ",
    "\n",
    "=",
    "\n== h ==\n",
    "\n=",
    "[[b|c]]",
    "[[",
    "]]",
    "[",
    "{",
    "}",
    "{{",
    "}}",
    "|",
    "-{",
    "}-",
    "<!--c-->",
    "\n<!--c-->\n",
    "<!--",
    "-->",
    "<!-->",
    "<!--->",
    "<!---->",
    "<nowiki><!--></nowiki>",
    "<nowiki><!---></nowiki>",
    "<ref>r</ref>",
    "<ref>",
    "</ref>",
    "<ref ",
    "<ref",
    "<pre>",
    "</pre>",
    "<nowiki>|}}</nowiki>",
    "<nowiki />",
    ">",
    "/>",
    "<noinclude>",
    "</noinclude>",
    "<noinclude>n</noinclude>",
    "<onlyinclude>",
    "</onlyinclude>",
    "<onlyinclude>o</onlyinclude>",
    "<includeonly>",
    "<includeonly>i</includeonly>",
    "<includeonly><pre></includeonly>",
    "<includeonly>[[</includeonly>",
    "<includeonly>{{</includeonly>",
    "<includeonly><!--</includeonly>",
    "</noinclude",
    "<INCLUDEONLY>",
    "</includeonly>",
    "<br>",
    "😀"
  )

  private val plain = Vector("x", "y z", "1", "[[b|c]]", "{{b|c=d}}", "{{b|1}}", "", "<!--c-->")

  private final class Maker(random: Random):

    def oneOf[A](from: Vector[A]): A = from(random.nextInt(from.size))

    private def some(most: Int)(make: => String): String =
      Vector.fill(random.nextInt(most + 1))(make).mkString

    /** Mostly plain, so that most calls are whole. */
    private def piece: String = if random.nextInt(8) == 0 then oneOf(pieces) else oneOf(plain)

    private def blank: String = oneOf(Vector("", "", " ", "\n", "\n  ", "<!--c-->", "\n<!--c-->\n"))

    def name: String = oneOf(Vector("a", "bb", "1", "2", "3", "ccc"))

    private def argument(depth: Int): String =
      val content = if depth > 0 && random.nextInt(4) == 0 then call(depth - 1) else some(2)(piece)
      val value = s"$blank$content$blank"
      if random.nextBoolean() then s"|$blank$name$blank=$value" else s"|$value"

    private def call(depth: Int): String = s"{{t$blank${some(4)(argument(depth))}}}"

    def page: String =
      val calls = s"${some(2)(oneOf(pieces))}${call(2)}${some(2)(oneOf(pieces))}${call(1)}"
      if random.nextInt(4) == 0 then s"<ref>$calls</ref>" else calls

    def value: String = random.nextInt(3) match
      case 0 => oneOf(plain)
      case 1 => oneOf(pieces)
      case _ => some(4)(oneOf(pieces))

  /** A value to set in the call `n` of a page, `None` to remove the parameter. */
  private final case class Setting(n: Int, name: String, value: Option[String])

  private final case class Counts(set: Int, refused: Int):
    def add(done: Boolean): Counts =
      if done then copy(set = set + 1) else copy(refused = refused + 1)

  /** Where a place of a page that is in no change stands after `changes`. */
  private def moved(at: Int, changes: Vector[Edit.Change]): Int =
    at + changes.filter(_.span.end <= at).map(change => change.text.length - size(change.span)).sum

  /** The same for the end of something: what is added there comes after it. */
  private def movedEnd(at: Int, changes: Vector[Edit.Change]): Int =
    moved(at, changes.filter(change => change.span.start < at))

  private def size(span: Span): Int = span.end - span.start

  private def touches(span: Span, changes: Vector[Edit.Change]): Boolean =
    changes.exists(change => change.span.start < span.end && span.start < change.span.end)

  /** The calls of `page` that begin in none of `spans`. */
  private def callsOutside(page: Document, spans: Vector[Span]): Vector[TemplateCall] =
    page.templates.filterNot: call =>
      spans.exists(span => span.start <= call.node.span.start && call.node.span.start < span.end)

  /** The places of the new texts. */
  private def written(changes: Vector[Edit.Change]): Vector[Span] =
    val sorted = changes.sortBy(change => (change.span.start, change.span.end))
    val grown = sorted.scanLeft(0)((sum, change) => sum + change.text.length - size(change.span))
    sorted
      .zip(grown)
      .map: (change, by) =>
        Span(change.span.start + by, change.span.start + by + change.text.length)

  /** Checks that the calls outside the changes are the same, and so is each of their parameters
    * that holds no change.
    */
  private def othersAreSame(
      before: Document,
      after: Document,
      changes: Vector[Edit.Change],
      isSet: (TemplateCall, String) => Boolean
  ): Unit =
    val old = callsOutside(before, changes.map(_.span))
    val now = callsOutside(after, written(changes))
    now.map(_.node.span.start) shouldBe old.map(call => moved(call.node.span.start, changes))
    old
      .zip(now)
      .foreach: (was, is) =>
        is.isFunction shouldBe was.isFunction
        if !touches(was.node.name.span, changes) then is.name shouldBe was.name
        val added = changes.count(_.span == endOf(was))
        val left = was.parameters.zipWithIndex
          .filterNot((parameter, _) => isRemoved(parameter.argument, changes))
        is.parameters.size shouldBe left.size + added
        left.zipWithIndex.foreach: (old, now) =>
          val (parameter, n) = old
          val nameIsKept = !parameter.argument.name.exists(part => touches(part.span, changes))
          if nameIsKept || isSet(was, parameter.name) then
            is.parameters(now).name shouldBe parameter.name
          if !isSet(was, parameter.name) && !touches(parameter.argument.value.span, changes) then
            is.valueAt(now) shouldBe was.valueAt(n)

  private def isRemoved(argument: Argument, changes: Vector[Edit.Change]): Boolean =
    changes.exists: change =>
      change.text.isEmpty && change.span.start < argument.value.span.start &&
        argument.value.span.end == change.span.end

  /** What a page has at a place of its source: a node, or a parameter with its name. */
  private final case class Mark(what: String, span: Span)

  /** `span` without the blanks at its ends: whether they belong to a comment or to the text beside
    * it, and to a value or to a new parameter after it, may change.
    */
  private def withoutBlanks(page: Document, span: Span): Span =
    val text = page.text(span)
    val start = span.start + Blanks.leading(text).length
    Span(start, math.max(start, span.end - Blanks.trailing(text).length))

  /** What stands in `page` as it is transcluded, but for what begins in one of `spans` and for the
    * parameters that hold one of them in the name or are set.
    */
  private def included(page: Document, spans: Vector[Span]): Vector[Mark] =
    val inclusion = Inclusion(page.source, syntax)
    def inSource(span: Span) =
      if span.start == span.end then Span(inclusion.place(span.start), inclusion.place(span.start))
      else Span(inclusion.place(span.start), inclusion.place(span.end - 1) + 1)
    val read = parse(inclusion.text)
    val nodes = read.all
      .collect:
        case node: Node.Template  => Mark("call", node.span)
        case node: Node.Parameter => Mark("parameter", node.span)
        case node: Node.Extension => Mark(node.tag, node.span)
        case node: Node.Heading   => Mark("heading", node.span)
        case node: Node.Link      => Mark("link", node.span)
        case node: Node.Comment   => Mark("comment", withoutBlanks(read, node.span))
      .toVector
    def isChanged(span: Span) =
      val written = inSource(span)
      spans.exists(changed => changed.start < written.end && written.start < changed.end)
    val arguments =
      for
        call <- read.templates
        parameter <- call.parameters
        value = parameter.argument.value.span
        // The mark before a value belongs to a change of the value.
        if !isChanged(Span(value.start - 1, value.start))
        if !parameter.argument.name.exists(name => isChanged(name.span))
      yield
        val filled = withoutBlanks(read, value)
        // The end of what holds a change depends on the blanks of the new value.
        val kept = if isChanged(value) then filled.copy(end = filled.start) else filled
        Mark(s"= ${parameter.name}", kept)
    (nodes ++ arguments ++ inclusion.leftOut.map(Mark(LeftOut, _)))
      .map(mark => if mark.what == LeftOut then mark else mark.copy(span = inSource(mark.span)))
      .filterNot(mark => spans.exists(span => begins(mark.span, span)))

  private val LeftOut = "left out"

  /** Whether `inner` begins in `span`; an empty one at its end counts, since the value before the
    * `}}` of a call may be empty.
    */
  private def begins(inner: Span, span: Span): Boolean =
    span.start <= inner.start &&
      (inner.start < span.end || (inner.start == inner.end && inner.start == span.end))

  /** Whether a change only writes the number of a parameter, which is no other parameter then. */
  private def isNumber(change: Edit.Change): Boolean =
    size(change.span) == 1 && change.text.matches("\\|[0-9]+=")

  /** Checks that the page reads the same for the pages that transclude it, outside the changes. */
  private def isIncludedTheSame(
      before: Document,
      after: Document,
      changes: Vector[Edit.Change]
  ): Unit =
    val values = changes.filterNot(isNumber)
    val was = included(before, values.map(_.span))
      .map(mark =>
        mark.copy(span = Span(moved(mark.span.start, changes), movedEnd(mark.span.end, changes)))
      )
    val texts = changes.sortBy(change => (change.span.start, change.span.end)).zip(written(changes))
    val now = included(
      after,
      texts.collect {
        // The new line before an added parameter belongs to the one before it.
        case (change, span) if !isNumber(change) =>
          span.copy(start = span.start + Blanks.leading(change.text).length)
      }
    )
    withClue("lost: ")(was.diff(now) shouldBe empty)
    withClue("new: ")(now.diff(was) shouldBe empty)

  /** Where a parameter is added to `call`. */
  private def endOf(call: TemplateCall): Span =
    val at = call.node.span.end - 2
    Span(at, at)

  /** Checks that a change that may take no other call away is the same as one that may, or is
    * refused, and that it is refused only where the text of such a call goes.
    */
  private def checkSwallowed(page: Document, call: TemplateCall, setting: Setting): Swallows =
    def changes(swallowed: Swallowed) = Try:
      setting.value
        .fold(call.remove(setting.name, swallowed))(call.set(setting.name, _, swallowed))
        .changes
    val (careful, all) = (changes(Swallowed.Refuse), changes(Swallowed.Drop))
    careful.foreach(changes => all.toOption shouldBe Some(changes))
    all.foreach: changes =>
      val gone = changes.filter(change => page.text(change.span) != change.text)
      val lost = page.templates.exists: other =>
        val source = page.text(other.plain.span)
        other.title.isDefined && other.title == call.title && gone.exists: change =>
          change.span.start <= other.plain.span.start &&
            other.plain.span.start < change.span.end && !change.text.contains(source)
      if lost then careful.isFailure shouldBe true
      if careful.isFailure then
        gone.exists(change => Named.findFirstIn(page.text(change.span)).isDefined) shouldBe true
    // A call without a title, as with a call in its name, is compared with none.
    careful.toOption
      .filter(_ => call.name == "t")
      .foreach: changes =>
        // What follows a comment that does not end where it should is hidden from the count.
        if !(page.source +: changes.map(_.text)).exists(hasOpenComment) then
          beginnings(put(page.source, changes)) should be >= beginnings(page.source)
    all.fold(
      _ => Swallows.None,
      swallows(page, _)
    )

  /** What a change would take away of other calls. */
  private enum Swallows:
    /** None, or a whole one, or one in a tag without wikitext. */
    case None

    /** No whole call, but the beginning of one in the content of a tag that holds wikitext. */
    case Beginning

    /** Neither, but a beginning that is in no tag: in one without an end, which is text. */
    case BeginningInText

  /** How many calls of `t` begin in `source`, by their characters alone. Comments may stand around
    * the name; a brace before the two may make a parameter of it.
    */
  private def beginnings(source: String): Int =
    Beginning.findAllMatchIn(Comment.replaceAllIn(source, "\u0000")).size

  private def hasOpenComment(source: String): Boolean =
    WholeComment.replaceAllIn(source, "").contains("<!--")

  private val WholeComment = "(?s)<!--(?:(?!<!--).)*?-->".r

  private def put(source: String, changes: Vector[Edit.Change]): String =
    changes
      .sortBy(-_.span.start)
      .foldLeft(source): (text, change) =>
        text.substring(0, change.span.start) + change.text + text.substring(change.span.end)

  private val Named = """\{\{\s*t""".r
  private val Comment = "(?s)<!--.*?-->".r
  private val Beginning = """(?<!\{)\{\{[\s\x00]*t[\s\x00]*(?=\||\}\})""".r

  private def swallows(page: Document, changes: Vector[Edit.Change]): Swallows =
    def isGone(span: Span) = changes.exists: change =>
      change.span.start <= span.start && span.end <= change.span.end &&
        !change.text.contains(page.text(span))
    val tags = page.allWithoutLinks
      .collect { case tag: Node.Extension => tag }
      .filter(tag => isGone(tag.span) && beginnings(page.text(tag.span)) > 0)
      .toVector
    val inWikitext = tags.exists: tag =>
      tag.children.nonEmpty && tag.content.exists(span => beginnings(page.text(span)) > 0)
    val gone = changes.map(change => beginnings(page.text(change.span)) - beginnings(change.text))
    if page.templates.exists(call => call.name == "t" && isGone(call.plain.span)) then Swallows.None
    else if inWikitext then Swallows.Beginning
    else if tags.isEmpty && gone.sum > 0 then Swallows.BeginningInText
    else Swallows.None

  /** Makes the settings in one go and checks the page, or tells that they were refused. */
  private def check(source: String, settings: Vector[Setting]): Boolean =
    val page = parse(source)
    val calls = page.templates
    def edits = settings.map: setting =>
      val call = calls(setting.n)
      setting.value.fold(call.remove(setting.name, Swallowed.Drop)):
        call.set(setting.name, _, Swallowed.Drop)
    settings.foreach(setting => checkSwallowed(page, calls(setting.n), setting): Unit)
    val done = Try(edits).flatMap(edits => Try((edits, page.edited(edits))))
    done.failed.foreach(_ shouldBe an[IllegalArgumentException])
    done.foreach: (edits, changed) =>
      val changes = Edit.inPlaceOfRemoved(Edit.inOrder(edits))
      val after = parse(changed)
      // A call that another change replaces has nothing removed: it lacked the parameter.
      val outside = callsOutside(page, changes.map(_.span)).map(_.node.span)
      settings.foreach: setting =>
        val call = calls(setting.n).node.span
        if setting.value.isDefined || outside.contains(call) then
          val start = moved(call.start, changes)
          after.templates.find(_.node.span.start == start).flatMap(_.value(setting.name)) shouldBe
            setting.value
      val set = settings.map(setting => (calls(setting.n).node.span, setting.name)).toSet
      othersAreSame(page, after, changes, (call, name) => set((call.node.span, name)))
      isIncludedTheSame(page, after, changes)
      outsideIsSame(source, changed, settings.map(setting => calls(setting.n).node.span))
    done.isSuccess

  /** Whether what stands before the first and after the last of the changed calls is the same. */
  private def outsideIsSame(source: String, changed: String, calls: Vector[Span]): Unit =
    val start = calls.map(_.start).min
    val end = calls.map(_.end).max
    changed.startsWith(source.take(start)) shouldBe true
    changed.endsWith(source.drop(end)) shouldBe true
    ()

  /** Makes so many changes of each page, one in `removals` of them a removal, none when it is 0. */
  private def run(settingsOfOne: Int, removals: Int): Counts =
    val random = Random(Seed + settingsOfOne + removals)
    val maker = Maker(random)
    Iterator
      .fill(Pages)(maker.page)
      .map(source => (source, parse(source).templates.size))
      .filter((_, calls) => calls > 0)
      .foldLeft(Counts(0, 0)):
        case (counts, (source, calls)) =>
          val settings = Vector
            .fill(settingsOfOne):
              val removes = removals > 0 && random.nextInt(removals) == 0
              val value = Option.unless(removes)(maker.value)
              Setting(random.nextInt(calls), maker.name, value)
            .distinctBy(setting => (setting.n, setting.name))
          withClue(s"$source\n$settings\n")(counts.add(check(source, settings)))

  /** A list whose rows have tags that do not end where they should. */
  private def rows(random: Random): String =
    val maker = Maker(random)
    val values = Vector(
      "1",
      "<ref>s</ref>",
      "<ref name=x>",
      "<ref name=x />",
      "<ref name=x",
      "<poem>",
      "s</poem>",
      "<nowiki>",
      "</nowiki>",
      "<!--c-->",
      "{{b|1}}"
    )
    def argument = s"|${maker.name}=${maker.oneOf(values)}${maker.oneOf(Vector("", "\n"))}"
    def name = maker.oneOf(Vector("t", "t", "t\n", "t<!--c-->", " t "))
    Vector.fill(2 + random.nextInt(3))(s"{{$name$argument$argument}}").mkString("\n")

  behavior of "TemplateCall.set and remove"

  it should "take no other row of a broken list away unless asked to" in {
    val random = Random(Seed)
    val swallows =
      for
        source <- Vector.fill(Pages)(rows(random))
        page = parse(source)
        call <- page.templates.filter(_.name == "t")
        name <- call.values.keys
        value <- Vector(Some("9"), None)
      yield withClue(s"$source\n$name $value\n"):
        checkSwallowed(page, call, Setting(0, name, value))
    val inTags = swallows.count(_ == Swallows.Beginning)
    val inText = swallows.count(_ == Swallows.BeginningInText)
    info(s"of ${swallows.size} changes $inTags would take away a row that only begins in a tag")
    info(s"and $inText one that only begins in a tag without an end")
    inTags should be > Pages / 10
    inText should be > 0
  }

  behavior of "TemplateCall.set"

  it should "give the value set and leave the rest of any page, or refuse" in {
    val counts = run(1, removals = 0)
    counts.set should be > Pages / 5
    counts.refused should be > Pages / 5
  }

  it should "do so for several edits made in one go" in {
    val counts = run(3, removals = 0)
    counts.set should be > Pages / 50
    counts.refused should be > Pages / 5
  }

  behavior of "TemplateCall.remove"

  it should "take the parameter away and leave the rest of any page, or refuse" in {
    val counts = run(1, removals = 1)
    counts.set should be > Pages / 5
    counts.refused should be > Pages / 20
  }

  it should "do so for several edits made in one go" in {
    val counts = run(3, removals = 2)
    counts.set should be > Pages / 50
    counts.refused should be > Pages / 5
  }
