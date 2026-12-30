package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.FirstLetter
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Node, Siblings, WikiSyntax, Wikitext}

import Problem.Kind

/** The messages that one page asks for: those of the site, and of any other the source is asked
  * once, for no more than `limits.messages` of them. The texts that it gives are held as long as
  * the page is made, so they may have no more than `limits.mostText` characters together.
  */
private[expand] final class Messages(site: ExpansionSite, source: PageSource, limits: Limits):
  private val known = site.messages
  private val told = mutable.HashMap.empty[String, Option[MessageAnswer]]

  /** Those whose texts were too much. */
  private val tooLong = mutable.HashSet.empty[String]
  // scalafix:off DisableSyntax.var
  private var length = 0L
  private var asked = 0

  /** How many characters were read of messages that were filled in. */
  private var filled = 0L
  // scalafix:on DisableSyntax.var

  private val mostFilled = limits.includeBytes * Messages.ReadTimes

  private val texts = mutable.HashMap.empty[String, MessageText]
  private val trees = mutable.HashMap.empty[String, Document]

  /** How many characters are held of what the source has told. */
  def held: Long = length

  /** What is known of the message `key`, as [[Messages.keyOf]] writes it; `None` when the source
    * does not know about it. One that is not asked for, or that has too long a text, ends the call.
    */
  def apply(key: String): Option[MessageAnswer] =
    known.get(key).map(text => MessageAnswer.Found(Messages.withSpaces(text))).orElse {
      ask(Vector(key))
      if tooLong(key) then throw Unsupported.TooLong
      if !told.contains(key) then throw Unsupported(Kind.OverLimit("messages"))
      told.get(key).flatten
    }

  /** Asks in one question about those of `keys` that were not asked about before, as many as the
    * page may still ask for.
    */
  def ask(keys: Vector[String]): Unit =
    val left = keys.distinct.filterNot(key => known.contains(key) || told.contains(key))
    val (empty, named) = left.partition(_.isEmpty)
    val some = named.take(limits.messages - asked)
    empty.foreach(told(_) = Some(MessageAnswer.Missing))
    if some.nonEmpty then
      asked += some.size
      val answers = source.messages(some)
      some.foreach(key => told(key) = answers.get(key).flatMap(kept(key, _)))

  /** `text`, that of a message, with what is found out about it. */
  def read(text: String): MessageText = texts.getOrElseUpdate(text, MessageText(text))

  /** `message` with `values`, read as a page's text. One without a place for a value is read once;
    * all others may have no more characters together than twice what they could put in: reading
    * takes time, also of what is a comment and gives nothing.
    */
  def document(message: MessageText, values: Vector[String]): Document =
    if message.isFixed then
      trees.getOrElseUpdate(message.text, Wikitext.parse(message.text, site.syntax))
    else
      if filled <= mostFilled then filled += message.length(values).max(message.text.length.toLong)
      if filled > mostFilled then throw Unsupported.TooLong
      Wikitext.parse(message.filled(values), site.syntax)

  private def kept(key: String, answer: MessageAnswer): Option[MessageAnswer] = answer match
    case MessageAnswer.Found(text) if length + text.length > limits.mostText =>
      tooLong += key
      None
    case MessageAnswer.Found(text) =>
      length += text.length
      // Nothing in it can be taken for the mark of a tag.
      Some(MessageAnswer.Found(Siblings.readFrom(Messages.withSpaces(text))))
    case MessageAnswer.Missing => Some(answer)

private[wikitext] object Messages:

  /** The function that shows a message. */
  private[expand] val Int = "int"

  private val ReadTimes = 2

  /** The codes that MediaWiki reads in every message before anything else does
    * (`MessageCache::get`).
    */
  private val Spaces =
    Vector("&#32;" -> " ", "&nbsp;" -> "\u00a0", "&#160;" -> "\u00a0", "&shy;" -> "\u00ad")

  /** `text`, that of a message's page, as MediaWiki has the message; one that a wiki told of itself
    * is so already.
    */
  private def withSpaces(text: String): String =
    Spaces.foldLeft(text) { case (made, (code, space)) => made.replace(code, space) }

  /** The key of the message that a page calls `name` (`MessageCache::normalizeKey`). */
  def keyOf(name: String): String = FirstLetter.uncapitalised(name.replace(' ', '_'), "")

  /** The keys of the messages that the text of a page names itself, not by a call. */
  def namedIn(document: Document): Vector[String] =
    document.readNodes
      .collect { case Node.Template(_, name, _) => name.nodes }
      .collect { case Vector(Node.Text(span)) => span.in(document.source) }
      .flatMap(name => named(name, document.syntax))
      .toVector

  private def named(name: String, syntax: WikiSyntax): Option[String] =
    Option(name.indexOf(':'))
      .filter(colon => colon > 0 && syntax.functionId(name.substring(0, colon)).contains(Int))
      .map(colon => keyOf(Php.trimmed(name.substring(colon + 1))))

  /** Whether `key`, the name of a page, may be that of a message in one language, as `Sunday/de`,
    * which MediaWiki then has though there is no message by the whole key.
    */
  def mayBeOfLanguage(key: String): Boolean = key.contains('/')

  /** What stands for the message `key`, as the page writes it, when there is none
    * (`Message::format`).
    */
  def missing(key: String): String =
    s"⧼${Escaping.htmlWithApostrophe(key).replace("\u0338", "&#x338;")}⧽"
