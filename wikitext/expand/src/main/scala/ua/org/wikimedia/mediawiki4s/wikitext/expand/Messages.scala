package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.FirstLetter
import ua.org.wikimedia.mediawiki4s.wikitext.Siblings

/** The messages that one page asks for: those of the site, and of any other the source is asked
  * once. The texts that it gives are held as long as the page is made, so they may have no more
  * than `mostText` characters together.
  */
private[expand] final class Messages(
    known: Map[String, String],
    source: PageSource,
    mostText: Long
):
  private val told = mutable.HashMap.empty[String, Option[MessageAnswer]]

  /** Those whose texts were too much. */
  private val tooLong = mutable.HashSet.empty[String]
  private var length = 0L // scalafix:ok DisableSyntax.var

  /** How many characters are held of what the source has told. */
  def held: Long = length

  /** What is known of the message `key`, as [[Messages.keyOf]] writes it; `None` when the source
    * does not know about it.
    */
  def apply(key: String): Option[MessageAnswer] =
    known.get(key).map(text => MessageAnswer.Found(Messages.withSpaces(text))).orElse {
      ask(Vector(key))
      if tooLong(key) then throw Unsupported.TooLong
      told.get(key).flatten
    }

  /** Asks in one question about those of `keys` that were not asked about before. */
  def ask(keys: Vector[String]): Unit =
    val left = keys.distinct.filterNot(key => known.contains(key) || told.contains(key))
    val (empty, some) = left.partition(_.isEmpty)
    empty.foreach(told(_) = Some(MessageAnswer.Missing))
    if some.nonEmpty then
      val answers = source.messages(some)
      some.foreach(key => told(key) = answers.get(key).flatMap(kept(key, _)))

  private def kept(key: String, answer: MessageAnswer): Option[MessageAnswer] = answer match
    case MessageAnswer.Found(text) if length + text.length > mostText =>
      tooLong += key
      None
    case MessageAnswer.Found(text) =>
      length += text.length
      // Nothing in it can be taken for the mark of a tag.
      Some(MessageAnswer.Found(Siblings.readFrom(Messages.withSpaces(text))))
    case MessageAnswer.Missing => Some(answer)

private[wikitext] object Messages:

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

  /** Whether `key`, the name of a page, may be that of a message in one language, as `Sunday/de`,
    * which MediaWiki then has though there is no message by the whole key.
    */
  def mayBeOfLanguage(key: String): Boolean = key.contains('/')

  /** What stands for the message `key`, as the page writes it, when there is none
    * (`Message::format`).
    */
  def missing(key: String): String =
    s"⧼${Escaping.htmlWithApostrophe(key).replace("\u0338", "&#x338;")}⧽"
