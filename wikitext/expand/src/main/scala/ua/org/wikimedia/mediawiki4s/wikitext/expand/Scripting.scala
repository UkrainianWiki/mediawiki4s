package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.Instant

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.{Argument, Document, Wikitext}

import Problem.Kind

/** What runs the modules that pages call by `{{#invoke:…}}`: the module `mediawiki4s-wikitext-lua`
  * has one. Only this library can make others.
  */
trait Scripting:

  /** The parser functions beside `#invoke` that this has, by MediaWiki's ids. */
  private[mediawiki4s] def functions: Set[String]

  /** The variables that this has, by MediaWiki's ids. */
  private[mediawiki4s] def variables: Set[String]

  /** Whether this knows the items of Wikidata, for [[Scripts.signs]]. */
  private[mediawiki4s] def hasItems: Boolean

  /** What runs the modules of `page`; asked at its first call of one, or of one of [[functions]] or
    * [[variables]]. They have what is left of the work that a page may do after `workBefore`.
    */
  private[mediawiki4s] def begin(page: ScriptPage, workBefore: Long): Scripts

  /** What `{{#language:code|language}}` gives: the name of a language in another, or in itself.
    */
  private[mediawiki4s] def languageName(code: String, language: Option[String]): String

  /** Runs `expand`, the expansion of a page, where there is room for calls in one another. */
  private[mediawiki4s] def expanding[A](expand: => A): A

object Scripting:

  /** No modules: `{{#invoke:…}}` stays as it is written, with a [[Problem.Kind.NoFunction]]. */
  val None: Scripting = new Scripting:
    private[mediawiki4s] def functions: Set[String] = Set.empty
    private[mediawiki4s] def variables: Set[String] = Set.empty
    private[mediawiki4s] def hasItems: Boolean = false
    private[mediawiki4s] def begin(page: ScriptPage, workBefore: Long): Scripts =
      throw Unsupported(Kind.NoFunction(Functions.Invoke))
    private[mediawiki4s] def languageName(code: String, language: Option[String]): String =
      throw Unsupported(Kind.NoFunction("language"))
    private[mediawiki4s] def expanding[A](expand: => A): A = expand

/** Runs the modules of one page. */
private[mediawiki4s] trait Scripts:

  /** The text that `{{#invoke:module|function|arguments}}` gives, the notice of an error too.
    * `function` is expanded when it is asked for: a module that is not there comes first.
    */
  def invoke(
      module: String,
      function: => String,
      arguments: Vector[Passed],
      caller: ScriptFrame
  ): String

  /** The wikitext that the function `id`, one of [[Scripting.functions]], gives. */
  def function(id: String, call: ExtensionCall): String

  /** The text of the variable `id`, one of [[Scripting.variables]]. */
  def variable(id: String): String

  /** Where those of `asked`, signs of a formula, lead by the item `item`, which tells what the
    * signs of its formula stand for. Asked only of one that [[Scripting.hasItems]].
    */
  def signs(item: EntityId, asked: Set[String]): Map[String, SignLink]

  /** The work so far, as [[Scripting.begin]] takes it. */
  def work: Long

  /** Tells that an outermost call was given up, whose tags are forgotten. */
  def giveUp(): Unit

  /** The notice for `{{#invoke:module}}`. */
  def withoutFunction: String

/** The page of what a sign in a formula stands for: its full address, and what the thing is called
  * in the wiki's language, or nothing.
  */
private[mediawiki4s] final case class SignLink(address: String, title: String)

/** A call of a parser function that an extension has: `first` is what stands after the `:`. */
private[mediawiki4s] final class ExtensionCall private[expand] (
    val first: String,
    frame: ScriptFrame
):
  /** The argument `name`, expanded when it is first asked for. */
  def argument(name: String): Option[String] = frame.argument(name)

/** An argument of a call: as it is written, or a text that is ready. */
private[mediawiki4s] type Passed = Argument | Ready

/** What the modules of a page may ask of it. */
private[mediawiki4s] final class ScriptPage private[expand] (run: Run):

  /** The categories that modules asked about, each of which counted once. */
  private val categories = mutable.Set.empty[PageTitle]

  def site: ExpansionSite = run.site
  def titles: Titles = run.titles
  def title: Title = run.page

  /** The time of the expansion, on which the page depends from then on. */
  def now: Instant = run.now

  /** A frame of the page without arguments, which data is made in. */
  def empty: ScriptFrame = ScriptFrame(Frame.root(run, ""), None)

  /** The text of the page `title`, which the page depends on from then on; `None` when there is no
    * such page.
    */
  def source(title: Title): Option[String] =
    val name = titles.pageTitle(title)
    val text = run.pages.source(title, name)
    if text.isEmpty then run.missing(name)
    text

  /** The text of the page `title` for a module that asks what a page has: that of the page itself
    * makes it no template of its own.
    */
  def content(title: Title): Option[String] =
    val name = titles.pageTitle(title)
    if name == titles.pageTitle(run.page) then run.pages.ownSource(name) else source(title)

  /** The JSON of the table `title` of Commons, `None` when there is none. */
  def data(title: TitleText): Option[String] = run.pages.data(title)

  /** Keeps that the page took `aspect` of `entity`, as [[EntityUse]] has it. */
  def uses(entity: EntityId, aspect: String): Unit = run.pages.uses(EntityUse(entity, aspect))

  /** Counts a question that costs a wiki much, and tells whether it may be asked. */
  def expensive(): Boolean = run.mayAsk()

  /** The notice `key`, in which calls are expanded as in any message. */
  def notice(key: String, values: String*): String =
    val text =
      if run.isOfExtension(key) then run.message(key, values*) else run.notice(key, values*)
    if !text.contains("{{") then text
    else
      val document = Wikitext.parse(text, site.syntax)
      Frame.root(run, text).expand(document.nodesWithoutLinks.iterator)

  /** The wiki's own text of the message `key`, else MediaWiki's in English. */
  def message(key: String): String = run.notice(key)

  /** What the wiki has for the message that a module calls `name`; that nobody knows is a
    * [[Problem]].
    */
  def messageOf(name: String): MessageAnswer = run.messageOf(name)

  /** What is shown for a message `name` that the wiki lacks. */
  def withoutMessage(name: String): String = Messages.missing(name)

  def note(kind: Kind): Unit = run.note(kind)

  /** `text` without the marks of tags. */
  def withoutTags(text: String): String = Marks.removed(text)

  /** `text` with `change` made on what each `<nowiki>` is put back as, in place of its mark: the
    * whole tag, or in a page as it is viewed the HTML of what it holds.
    */
  def withNowiki(text: String)(change: String => String): String =
    run.marks.withNowiki(text)(tag => change(run.nowiki(tag)))

  /** `text` with every `<nowiki>` put back so, also those that stand in another. */
  def withEveryNowiki(text: String): String = run.marks.withEveryNowiki(text)(run.nowiki)

  /** A mark that stands for `html`, which no function changes. */
  def html(html: String): String =
    if !run.marks.mayHold(html.length.toLong) then throw Unsupported.TooLong
    run.marks.item(html)

  /** What `{{function:name|query}}` gives for one of `localurl`, `fullurl` and `canonicalurl`,
    * `None` when `name` is no title.
    */
  def address(function: String, name: String, query: String): Option[String] =
    Urls.of(function, name, query, run)

  /** The address of `title` as `{{function:…}}` writes it. */
  def address(function: String, title: Title, query: String): String =
    Urls.ofTitle(function, title, query, run)

  /** The name of `title` without its namespace, as it stands in an address. */
  def partialAddress(title: Title): String = Urls.ofPage(title.text.value)

  /** Whether the wiki that `prefix` leads to is of the same group as this one. */
  def isLocal(prefix: String): Boolean = run.site.otherWiki(prefix).local

  /** Whether `title` is a page. Who asks counts it by [[expensive]]. */
  def exists(title: Title): Boolean = run.isPage(title)

  /** What is known of the file `title`, one of `Media:` or `File:`; `None` when there is none. Who
    * asks counts it by [[expensive]].
    */
  def file(title: Title): Option[FileFacts] =
    run.pages.file(title.copy(ns = Namespace.Media, fragment = None))

  /** The levels of protection of `title` for each action; `None` when the page may ask no more. */
  def protections(title: Title): Option[Vector[(String, Vector[String])]] =
    Protection.of(run, title).map(_.all)

  /** What the wiki counts, `None` when the source does not know it. */
  def numbers: Option[SiteInfo.Numbers] = run.pages.numbers

  /** Counts the first question of the page's modules about the category `title`, and tells whether
    * it may be asked.
    */
  def mayAskCategory(title: Title): Boolean =
    val name = titles.pageTitle(title)
    val may = categories(name) || expensive()
    if may then categories += name
    may

  /** How many pages the category `title` has, `None` when the source does not know it. Who asks
    * counts it by [[mayAskCategory]].
    */
  def categorySize(title: Title): Option[CategorySize] = run.pages.categorySize(title)

  /** The number of the page `title`, which is there. */
  def id(title: Title): Long = run.pages.id(title).value

  /** The content model of the page `title`, which is there; one that nobody knows is a [[Problem]].
    */
  def model(title: Title): String = run.pages.model(title)

  /** Whether `title`, one that may be a page, is of disambiguation or leads to such a page. Who
    * asks counts it by [[expensive]].
    */
  def isDisambiguation(title: Title): Boolean = run.pages.isDisambiguation(title)

  /** The page that the wikitext `text` is only a redirect to. */
  def redirect(text: String): Option[Title] = run.pages.redirect(text)

  /** The code of the language in which the page `title` is written. */
  def languageOf(title: Title): String = LanguageRules.codeOf(title, site.general.lang)

  /** What `code`, a language's, decides; one that is not here is a [[Problem.Kind.NoLanguage]]. */
  def language(code: String): ScriptLanguage =
    ScriptLanguage(run, run.rulesOf(code))

  /** `text` with a capital or a small letter first, as the language `code` has them. */
  def capitalised(text: String, code: String): String = FirstLetter.capitalised(text, code)
  def uncapitalised(text: String, code: String): String = FirstLetter.uncapitalised(text, code)

  /** The one of `forms` for the account `name`, of which nothing is known here. */
  def formOf(name: String, forms: Vector[String]): String = Words.formOf(name, forms, titles)

  /** The full address of the page. */
  def ownAddress: String = Urls.ofPage(run)

  /** `{{anchorencode:text}}`. */
  def anchor(text: String): String = Anchors.inAttribute(text, run)

  /** What `#expr` gives for `text`, `None` for what is no expression. */
  def expression(text: String): Option[String] = Expression.value(text).toOption

/** Why a time cannot be written: it is none, or its year is below 0 or over 9999. */
private[mediawiki4s] enum TimeFault:
  case NoTime, TooSmall, TooBig

/** Numbers, words and times in one language. */
private[mediawiki4s] final class ScriptLanguage private[expand] (run: Run, rules: LanguageRules):
  import ScriptLanguage.*

  private lazy val numbers = run.numbersOf(rules)

  /** The number `text` in groups, or without them. */
  def number(text: String, isGrouped: Boolean): String =
    if isGrouped then numbers.written(text) else numbers.ungrouped(text)

  /** What [[number]] was before. */
  def read(text: String): String = numbers.read(text)

  /** The one of `forms` for `number`, a text as PHP writes numbers, and whether it is a whole one
    * there.
    */
  def plural(number: String, isWhole: Boolean, forms: Seq[String]): String =
    Words.formFor(PluralRules.Count(number, isWhole), forms, rules)

  /** `word` in the case `name`. */
  def inCase(word: String, name: String): String =
    def notHere = throw Unsupported(Kind.NoLuaFunction("mw.language:convertGrammar"))
    if name == "@metadata" then notHere
    rules.cases.inCase(word, name) match
      case WordCases.Changed.To(changed) => changed
      case WordCases.Changed.NotHere     => notHere

  /** The month `number`, from 1, as a value of an item has it before the year. */
  def month(number: Int): String = month(number, "valueMonth")

  /** Day `number` of `month`, as a value of an item has it before the year. */
  def day(number: Int, month: Int): String =
    val format = DayOfValue.findFirstIn(rules.time.formats("valueDate")).getOrElse("j")
    s"${inValue(format, 1, number)} ${this.month(month, "valueDate")}"

  private def month(number: Int, name: String): String =
    inValue(MonthOfValue.findFirstIn(rules.time.formats(name)).getOrElse("F"), number, 1)

  private def inValue(format: String, month: Int, day: Int): String =
    time(format, s"2001-$month-$day", isLocal = false).getOrElse("")

  /** `date` as `format` has it, or why it cannot be written. An empty one is the time of the
    * expansion.
    */
  def time(format: String, date: String, isLocal: Boolean): Either[TimeFault, String] =
    run.times.forModule(Times.Request(format, date, rules.code, isLocal))

private object ScriptLanguage:

  /** What Wikibase takes of the format of a date for the day and for the month of a value, whatever
    * else stands there (`MwTimeIsoFormatter.php`).
    */
  private val DayOfValue = "(?:d|(?<!x)j)[.,]?".r
  private val MonthOfValue = "(?:[FMn]|(?<!x)m|xg)[.,]?".r

private[mediawiki4s] object ScriptPage:

  /** What stands before and after the name and the number of a mark. */
  val MarkStart: String = Marks.Prefix
  val MarkEnd: String = Marks.Suffix

/** The arguments that a module or its caller was given, and what a module can have expanded with
  * them. `parent` is the one of the page that called the module's.
  */
private[mediawiki4s] final class ScriptFrame private[expand] (
    frame: Frame,
    val parent: Option[ScriptFrame]
):
  import ScriptFrame.*

  private val run = frame.run

  /** The page of this frame. */
  def title: PageTitle = frame.title

  /** The argument called `name`, expanded when it is first asked for. */
  def argument(name: String): Option[String] = frame.argument(name)

  /** All arguments in MediaWiki's order: the numbered ones first. */
  def arguments: Vector[(String, String)] =
    frame.names.flatMap(name => argument(name).map(name -> _))

  /** One with `arguments` of its own, for the page `title` or for this one. */
  def child(title: Option[Title], arguments: Vector[Passed]): ScriptFrame =
    val name = title.fold(frame.title)(run.titles.pageTitle)
    ScriptFrame(frame.called("", name, arguments, startsLine = false), Some(this))

  /** `text` expanded as if it stood in the text of this frame. */
  def preprocess(text: String): String =
    if text.length > run.limits.mostText then throw Unsupported.TooLong
    // What a page itself holds is not put into another
    val read = if frame.depth == 0 then Wikitext.parse else Wikitext.parseTranscluded
    val document = read(text, run.site.syntax)
    frame.reading(document).expand(document.nodesWithoutLinks.iterator)

  /** `{{title|arguments}}`. */
  def template(title: Title, arguments: Vector[Ready]): Template =
    if frame.depth >= run.limits.templateDepth then
      run.note(Kind.OverLimit("templateDepth"))
      Template.TooDeep
    else
      Substitution.refuseElsewhere(title)
      val reached = run.pages.template(title, run.titles.pageTitle(title))
      reached.page match
        case None =>
          run.missing(reached.name)
          Template.Missing
        case Some(_) if frame.isOpen(reached.name) => Template.Loop
        case Some(document)                        =>
          val opened = frame.called(document.source, reached.name, arguments, startsLine = false)
          Template.Expanded(opened.expand(document.nodesWithoutLinks.iterator))

  /** What the parser function `name` gives for `first` and `rest`, `None` when there is none. The
    * blanks around `first` count only for a function of Wikidata's extension.
    */
  def function(name: String, first: String, rest: Vector[Ready]): Option[String] =
    for
      id <- run.site.syntax.functionId(name)
      argument = if run.scripting.functions(id) then first else Php.trimmed(first)
      text <- Functions.result(id, FunctionCall(argument, rest, frame)) match
        case Result.Text(text)     => Some(text)
        case Result.Wikitext(text) => Some(expanded(Wikitext.parse(text, run.site.syntax), rest))
        case Result.PartOf(page, text) =>
          Some(expanded(Wikitext.parse(text, run.site.syntax), rest, page))
        case Result.Message(message, values) =>
          Some(expanded(run.messages.document(message, values), rest))
        case Result.NotFound => None
    yield text

  private def expanded(document: Document, arguments: Vector[Ready]): String =
    expanded(document, arguments, frame.title)

  private def expanded(document: Document, arguments: Vector[Ready], page: PageTitle): String =
    frame
      .called(document.source, page, arguments, startsLine = false)
      .expand(document.nodesWithoutLinks.iterator)

private[mediawiki4s] object ScriptFrame:

  /** What comes of a template that a module asks for. */
  enum Template:
    case Expanded(text: String)
    case TooDeep
    case Missing
    case Loop

/** An argument that is a text already, in which nothing is expanded. One without a name of its own
  * has its number as `name`.
  */
private[mediawiki4s] final case class Ready(name: String, value: String, isNamed: Boolean)
