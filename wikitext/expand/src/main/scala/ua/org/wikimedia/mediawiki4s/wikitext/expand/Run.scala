package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.{Instant, ZoneOffset}

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.TitleTags
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Node, Siblings, Span, Wikitext}

import Problem.Kind
import Run.Facts

/** One expansion of one page: what it has counted, made and asked for so far. One thread uses it.
  *
  * @param page
  *   the page that is expanded, by which `{{/x}}` and `{{PAGENAME}}` go in its templates too
  * @param text
  *   the text of that page
  */
private[expand] final class Run(
    val site: ExpansionSite,
    val page: Title,
    val titles: Titles,
    val pages: Templates,
    val messages: Messages,
    val limits: Limits,
    at: Instant,
    val state: Option[PageState],
    val scripting: Scripting,
    val purpose: Purpose,
    text: String
):
  private val notices = Notices(site.messages)
  val marks: Marks = Marks(
    limits,
    (key, number, limit) =>
      note(Kind.OverLimit(limit))
      Marks.errorSpan(notice(key, number.toString))
  )

  /** The protocols of the wiki's addresses. */
  lazy val protocols: Protocols = Protocols(site.syntax.words.protocols)

  /** Reads the titles that the page gives itself. */
  lazy val titleTags: TitleTags = TitleTags(site.syntax.words.protocols)

  /** The rules of the language that the page is written in. */
  lazy val language: LanguageRules = rulesOf(LanguageRules.codeOf(page, site.general.lang))

  /** The rules of the language `code`. */
  def rulesOf(code: String): LanguageRules =
    site.rulesOf(code).getOrElse(throw Unsupported(Kind.NoLanguage(code)))

  /** The numbers of that language. */
  lazy val numbers: Numbers = numbersOf(language)

  /** The numbers of `rules`, with the wiki's own words for what is none in its own language. */
  def numbersOf(rules: LanguageRules): Numbers =
    if rules.code == site.general.lang then
      Numbers(rules, notices.own("formatnum-nan"), word("formatnum-nan", rules.notANumber))
    else Numbers(rules, Some(rules.notANumber), rules.notANumber)

  /** The bytes of the page's revision, or of its text, which MediaWiki knows of one that is saved
    * or made into HTML.
    */
  lazy val size: Long = state match
    case Some(saved: PageState.Saved) => saved.size.getOrElse(Escaping.bytes(text))
    case _                            =>
      if purpose == Purpose.Html then Escaping.bytes(text) else 0L

  /** The times that the page has written. */
  lazy val times: Times = Times(this)

  /** How far the wiki's clocks are from UTC now. MediaWiki has only that for the time at which a
    * page was saved, also in the other half of the year.
    */
  def presentOffset: ZoneOffset =
    val offset = site.zone.getRules.getOffset(at)
    clockOffset = Some(offset)
    offset

  /** What runs the modules that the page calls. */
  def scripts: Scripts =
    begun.getOrElse:
      val made = scripting.begin(ScriptPage(this), workBefore)
      begun = Some(made)
      made

  /** The calls that gave the tags. */
  private val places = ByIdentity[Span]

  /** What `{{PAGESINCATEGORY:…}}` was told of categories, `None` past the limit. */
  private val categories = mutable.HashMap.empty[PageTitle, Option[Option[CategorySize]]]
  private val headingsOf = mutable.HashMap.empty[PageTitle, HeadingLines]
  private val partTagsOf = mutable.HashMap.empty[PageTitle, PartTags]
  private val names = mutable.HashMap.empty[(String, Boolean), Called]
  private val problems = mutable.ArrayBuffer.empty[Problem]

  /** The same ones: each is told once. */
  private val told = mutable.HashSet.empty[Problem]
  private val pieces = mutable.ArrayBuffer.empty[Piece]
  // One thread runs one expansion.
  // scalafix:off DisableSyntax.var
  /** What the page has set for itself so far. */
  var facts: Facts = Facts(None, None, Places.None, besidePage = 0L)

  /** Is told of the tags of the page. */
  private var tags: TagsOfPage = TagsOfPage.Ignored
  private var call = Span(0, 0)
  private var nodes = 0
  private var depth = 0
  private var templateBytes = 0L
  private var argumentBytes = 0L
  private var gone = 0L
  private var expensive = 0

  /** What is left for all texts that are expanded apart from the page. */
  private var leftApart = limits

  /** The work of the modules of those texts so far, and of those before this one when it is one. */
  private var workApart = 0L
  private var workBefore = 0L
  private var readsTime = false
  private var clockOffset: Option[ZoneOffset] = None
  private var isInCall = false
  private var begun: Option[Scripts] = None

  /** The messages of extensions whose own text is not known, each told once. */
  private var lacking = Set.empty[String]
  // scalafix:on DisableSyntax.var

  /** What a text gets for the `<nowiki>` `tag` when its mark is taken out. */
  def nowiki(tag: Tag): String = tags.nowiki(tag).getOrElse(marks.source(tag))

  /** Expands the page; `reader` is told of its tags. */
  def expansion(document: Document, reader: TagsOfPage): Expansion =
    tags = reader
    call = Span(0, document.source.length)
    if purpose != Purpose.Saving then messages.ask(Messages.namedIn(document))
    pages.expect(FileAddress.namedIn(document, titles))
    val marked = Frame.root(this, document.source).page(document.nodesWithoutLinks)
    call = Span(0, document.source.length)
    tags.ended()
    if Languages.hasVariants(site.general.lang) then
      Conversions
        .places(marked, pieces.toVector, document.source.length)
        .foreach: place =>
          call = place
          note(Kind.ScriptConversion)
    val text = marks.writtenOut(marked)
    Expansion(
      site.syntax,
      marks.tags,
      marked,
      text,
      problems.toVector,
      pages.used(readsTime, clockOffset),
      facts.defaultSort,
      facts.displayTitle,
      facts.places.all,
      pieces.toVector,
      marks.kept,
      pages.files,
      SectionStarts.of(document)
    )

  /** `text` of the page `title`, expanded apart from this page: with limits of its own, which all
    * such texts share, and told to nobody who reads tags. What it puts in counts for what this page
    * holds; its problems are the caller's to tell.
    */
  def expandedOn(title: Title, text: String): TagPage.Apart =
    val other =
      Run(
        site,
        title,
        titles,
        pages,
        messages,
        leftApart,
        at,
        Some(PageState.Unsaved),
        scripting,
        Purpose.Text(keepsComments = false),
        text
      )
    other.workBefore = workApart
    val expanded = other.alone(Wikitext.parse(Siblings.readFrom(text), site.syntax))
    leftApart = leftApart.copy(
      nodes = (leftApart.nodes - other.nodes).max(0),
      expensive = (leftApart.expensive - other.expensive).max(0)
    )
    workApart += other.begun.fold(0L)(_.work)
    readsTime ||= other.readsTime
    clockOffset = clockOffset.orElse(other.clockOffset)
    holdBeside(expanded.length + other.templateBytes)
    TagPage.Apart(expanded, other.problems.map(_.kind).distinct.toVector)

  private def alone(document: Document): String =
    messages.ask(Messages.namedIn(document))
    marks.writtenOut(Frame.root(this, document.source).page(document.nodesWithoutLinks))

  /** Whether `title` is a page, for `#ifexist`. */
  def isThere(title: Title): Boolean =
    if title.interwiki.isDefined || title.text.value.isEmpty then false
    else if title.ns == Namespace.Special then isSpecialPage(title)
    else if title.ns == Namespace.Media then mayAsk() && pages.askForFile(title)
    else
      pages.known(title) match
        case Some(isThere) => found(title, isThere)
        case None          =>
          // MediaWiki knows then whether there is one; the size, which may be 0, does not tell it
          val isKnown = isOfPage(title) || pages.isRead(title)
          (isKnown || mayAsk()) && found(title, pages.ask(title))

  /** Whether `title` is a page, a question that is counted elsewhere. */
  def isPage(title: Title): Boolean =
    if title.interwiki.isDefined || title.text.value.isEmpty then false
    else if title.ns.value < Namespace.Main.value then isSpecialPage(title)
    else found(title, pages.known(title).getOrElse(pages.ask(title)))

  /** One that the wiki does not list may still be there. */
  private def isSpecialPage(title: Title): Boolean =
    site.specialPage(title).isDefined ||
      (throw Unsupported(Kind.SpecialPage(title.text.value)))

  private def found(title: Title, isThere: Boolean): Boolean =
    if !isThere then missing(titles.pageTitle(title))
    isThere

  /** Tells that `title` is taken for missing, where the wiki would look further. */
  def missing(title: PageTitle): Unit =
    if Languages.hasVariants(site.general.lang) then note(Kind.Variants(title))

  /** Whether `title` is the page itself, which the wiki knows without a question. */
  def isOfPage(title: Title): Boolean = titles.pageTitle(title) == titles.pageTitle(page)

  /** How many pages the category `title` has for `{{PAGESINCATEGORY:…}}`. The first question about
    * it counts; past the limit it is empty for the rest of the page. A wiki whose language has
    * variants looks for a category without a page by its name in the others. What is wrong is told
    * at every call, since a call that is given up takes its problems with it.
    */
  def categorySize(title: Title): CategorySize =
    categories.getOrElseUpdate(
      titles.pageTitle(title),
      Option.when(mayAsk())(pages.categorySize(title))
    ) match
      case None =>
        note(Kind.OverLimit("expensive"))
        CategorySize.Empty
      case Some(told) =>
        val size = told.getOrElse(throw Unsupported(Kind.NoFunction("pagesincategory")))
        if Languages.hasVariants(site.general.lang) then isPage(title): Unit
        size

  /** Counts a question of `#ifexist` or of a module, and tells whether it may be asked. */
  def mayAsk(): Boolean =
    expensive += 1
    val isWithin = expensive <= limits.expensive
    if !isWithin then note(Kind.OverLimit("expensive"))
    isWithin

  /** What the name `whole` of a call is; a page calls most of its names many times. */
  def called(whole: String, hasArguments: Boolean): Called =
    val key = (whole, hasArguments)
    names.getOrElse(
      key, {
        val called = Called.read(whole, hasArguments, this)
        if whole.length <= Run.LongestKept && names.size < Run.MostKept then names(key) = called
        called
      }
    )

  /** The time of the expansion. */
  def now: Instant =
    readsTime = true
    at

  /** Puts what `body` gives in `out` for `node`, an outermost call; when something it needs is not
    * here, puts its source there and forgets what it has made. Tells whether all was here.
    */
  def outermost(node: Node, source: String, out: StringBuilder)(body: => Unit): Boolean =
    val from = out.length
    call = node.span
    val isWhole = attempt(node, source, out)(body)
    pieces += Piece(node.span, Span(from, out.length), isWhole)
    isWhole

  /** The same for a call in a text that came up in the page, which is no piece of it. */
  def attempt(node: Node, source: String, out: StringBuilder)(body: => Unit): Boolean =
    val from = out.length
    val (made, before) = (marks.size, facts)
    val (known, read, lacked) = (problems.size, places.size, lacking)
    val forget = tags.undo()
    val wasInCall = isInCall
    isInCall = true
    try
      body
      true
    catch
      case unsupported: Unsupported =>
        out.setLength(from)
        marks.cutTo(made)
        places.cutTo(read)
        forget()
        lacking = lacked
        begun.foreach(_.giveUp())
        facts = before
        told --= problems.iterator.drop(known)
        problems.takeInPlace(known)
        note(unsupported.kind)
        out ++= node.span.in(source)
        false
    finally isInCall = wasInCall

  /** Tells the reader of `tag`, which stands at `place`, and whether it must be made again at each
    * call.
    */
  def reads(tag: Tag, place: TagPlace): Boolean =
    places.put(tag, call)
    tags.read(tag, place)

  /** Runs `body` for a text that is not written where the page is read now, which it is given. */
  def elsewhere[A](body: Span => A): A =
    val (around, wasInCall) = (call, isInCall)
    isInCall = false
    try body(around)
    finally
      call = around
      isInCall = wasInCall

  /** Tells that what follows stands in `tag`, or without one at `outer`: its problems are those of
    * the call that gave `tag`, whose place this gives.
    */
  def standsIn(tag: Option[Tag], outer: Span): Span =
    call = tag.flatMap(places.get).getOrElse(outer)
    call

  /** Tells that what follows stands in `node` of the page, which is no call. */
  def outside(node: Node): Unit = call = node.span

  /** Tells `kind` of the outermost call, once. */
  def note(kind: Kind): Unit =
    val problem = Problem(kind, call)
    if told.add(problem) then problems += problem

  /** The notice `key`, in English when the wiki's own is not known. */
  def notice(key: String, values: String*): String =
    if !notices.isKnown(key) then note(Kind.MessageNotKnown(key))
    filled(notices.text(key), values)

  /** The message `key` of an extension as wikitext, which may have calls in it. That the wiki's own
    * is not known is told once.
    */
  def message(key: String, values: String*): String =
    val own = site.messages.get(key)
    if own.isEmpty && !lacking(key) then
      lacking += key
      note(Kind.MessageNotKnown(key))
    filled(own.getOrElse(Run.OfTags(key)), values)

  /** `text` with `values` in it; with too many characters the call is given up, or beside a call
    * the values are left out.
    */
  private def filled(text: String, values: Seq[String]): String =
    val message = MessageText(text)
    val all = values.toVector
    if message.length(all) <= limits.mostText then message.filled(all)
    else if isInCall then throw Unsupported.TooLong
    else
      note(Unsupported.TooLong.kind)
      text

  /** The message that the page calls `name`; it must be known whether there is one. */
  def messageOf(name: String): MessageAnswer =
    val key = Messages.keyOf(name)
    messages(key).getOrElse(throw Unsupported(Kind.MessageNotKnown(key)))

  /** Whether `key` is a message of an extension, for [[message]]. */
  def isOfExtension(key: String): Boolean = Run.OfTags.contains(key)

  /** The wiki's own word for `key`, `other` when it is not known. */
  def word(key: String, other: String): String =
    if notices.isKnown(key) then notices.text(key)
    else
      note(Kind.MessageNotKnown(key))
      other

  /** `text` so that a page shows it as it is. */
  def escaped(text: String): String = Escaping.wikitext(text, protocols)

  /** One of MediaWiki's calls of `PPFrame::expand`: counted, and not done past a limit. */
  def counted(expand: => String): String =
    nodes += 1
    if nodes > limits.nodes then
      note(Kind.OverLimit("nodes"))
      Marks.errorSpan("Node-count limit exceeded")
    else if depth > limits.expandDepth then
      note(Kind.OverLimit("expandDepth"))
      Marks.errorSpan("Expansion depth limit exceeded")
    else
      depth += 1
      try expand
      finally depth -= 1

  /** Tells that a tag of `length` characters is to be held. A page's own are held anyway; those
    * that its calls make are not without a bound.
    */
  def hold(length: Long): Unit =
    if isInCall && !marks.mayHold(length) then throw Unsupported.TooLong

  /** Tells that `length` characters more are to be held beside the text of the page: those of its
    * places, its indicators and its maps, which no limit of MediaWiki counts.
    */
  def holdBeside(length: Long): Unit =
    val held = facts.besidePage + length
    if held + messages.held > limits.mostText then throw Unsupported.TooLong
    facts = facts.copy(besidePage = held)

  /** The headings of `page`, which has `text`. */
  def headings(page: PageTitle, text: String): HeadingLines =
    headingsOf.getOrElseUpdate(page, HeadingLines(text, goesThrough))

  /** The tags of `page`, which has the text `document`, that name its parts. */
  def partTags(page: PageTitle, document: Document): PartTags =
    partTagsOf.getOrElseUpdate(page, PartTags(document, LabeledSections.tags(site.general.lang)))

  /** Whether the page has passed the limit of nodes, so that the notice of this stands for each
    * text from here on.
    */
  def isPastNodes: Boolean = nodes > limits.nodes

  /** Tells that a call goes through `length` characters of a page, or to the next of its lines,
    * which takes as long as [[Run.Step]] of them. This MediaWiki bounds by the time alone: each of
    * many calls may look for another part of one long page.
    */
  def goesThrough(length: Long): Unit =
    gone += length
    if gone > limits.mostText then throw Unsupported.TooLong

  /** Whether what is read now stands in a call, which can be left as it is written. */
  def standsInCall: Boolean = isInCall

  /** Whether calls may put in `before`, which is ASCII, and `text` too. */
  def takesTemplate(before: String, text: String): Boolean =
    val bytes = withText(templateBytes + before.length, text)
    bytes.foreach(templateBytes = _)
    bytes.isDefined

  /** How many bytes calls may still put in. */
  def roomForTemplate: Long = limits.includeBytes - templateBytes

  /** Whether parameters may put in `text` too. */
  def takesArgument(text: String): Boolean =
    val bytes = withText(argumentBytes, text)
    bytes.foreach(argumentBytes = _)
    bytes.isDefined

  /** `bytes` and those of `text`, `None` when they are too many. */
  private def withText(bytes: Long, text: String): Option[Long] =
    // A text has a byte for each of its characters at least.
    val whole =
      Option
        .when(bytes + text.length <= limits.includeBytes)(bytes + bytesOf(text))
        .filter(_ <= limits.includeBytes)
    if whole.isEmpty then note(Kind.OverLimit("includeBytes"))
    whole

  /** The bytes of the last long texts that were counted: a template may be given one of them many
    * times.
    */
  private val longTexts = mutable.Queue.empty[(String, Long)]

  private def bytesOf(text: String): Long =
    if text.length < Run.LongText then Escaping.bytes(text)
    else
      longTexts
        .collectFirst { case (known, bytes) if known eq text => bytes }
        .getOrElse:
          val bytes = Escaping.bytes(text)
          if longTexts.size == Run.LongKept then longTexts.dequeue(): Unit
          longTexts += text -> bytes
          bytes

private[expand] object Run:

  /** See `goesThrough`. */
  val Step: Long = 10

  /** Texts from this length are worth keeping the number of their bytes, for so many of them. */
  private val LongText = 10_000
  private val LongKept = 8

  /** The English messages of the extensions whose tags are read or whose modules are here. */
  private val OfTags =
    CiteMessages.English ++ StyleMessages.English ++ ItemMessages.English ++ MapMessages.English ++
      CoordinateMessages.English ++ IndicatorMessages.English ++ ImageMapMessages.English ++
      MathMessages.English ++ ScanMessages.English

  /** The names that are kept: no page's is longer, and so many are enough for any page. */
  private val LongestKept = 255
  private val MostKept = 10_000

  /** What a page sets for itself.
    *
    * @param besidePage
    *   how many characters are held beside its text
    */
  final case class Facts(
      defaultSort: Option[String],
      displayTitle: Option[String],
      places: Places,
      besidePage: Long
  )
