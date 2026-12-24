package ua.org.wikimedia.mediawiki4s.bots

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Using
import scala.util.control.NonFatal

/** What a value of a text is: a plural can go by a number only. */
enum MessageValue:
  case Text, Number

/** A text of a bot, by its key in the bot's files of texts. */
trait MessageKey:

  def key: String

  /** What the bot fills in: the first is `$1`. */
  def values: Seq[MessageValue]

/** A file of a bot's texts that is missing or is no JSON object of texts: `file`, such as
  * `uk.json`, is one of the bot's own.
  */
final class MessagesNotRead(file: String, cause: Option[Throwable])
    extends RuntimeException(
      s"the bot's file of texts is missing or broken: i18n/$file",
      cause.orNull
    )
    with SafeError.Coded:
  def code: String = file

/** A bot's texts in one language, English for those the language lacks.
  *
  * They are kept as MediaWiki keeps its own: a file a language, `i18n/{language}.json` in the bot's
  * resources, a JSON object of keys and texts, and `i18n/qqq.json` with notes for translators. In a
  * text `$1` to `$9` are the values the bot fills in, and `{{PLURAL:$1|page|pages}}` is the form
  * that goes with the number `$1`: the forms stand in the order of the language's categories in
  * CLDR (one, few and many in Ukrainian), the last one serves for those left out, and `12=a dozen`
  * is the form of that number alone.
  */
final case class Messages private (language: String, texts: Map[String, MessageText]):

  /** The text with the values filled in as they are: nothing in a value is read as markup. A number
    * is given as a number, or its plural is not known; to show it written otherwise, as `1,000`,
    * give that as a value of its own beside it.
    */
  def apply(key: MessageKey, values: Messages.Value*): String =
    texts.get(key.key).fold(s"⧼${key.key}⧽")(_.filled(values.toVector))

  /** The language the text is written in: English for one that this language lacks. */
  def languageOf(key: MessageKey): String =
    texts.get(key.key).fold(Messages.English)(_.plurals.language)

object Messages:

  /** What is filled in: a text, or a number that a plural can go by. */
  type Value = String | Int | Long

  /** The language every text of a bot is written in first. */
  val English: String = "en"

  /** What a file says of itself, under a key that is no text's. */
  private val Metadata = "@metadata"

  /** The texts of a language that has a file beside `anchor`. The bot knows which languages those
    * are; another one fails with [[MessagesNotRead]], as a broken file does.
    */
  def load(anchor: Class[?], language: String): Messages =
    of(language, read(anchor, language), read(anchor, English))

  /** The texts `own` of `language` over the English ones. */
  private[bots] def of(
      language: String,
      own: Map[String, String],
      english: Map[String, String]
  ): Messages =
    Messages(language, texts(English, english) ++ texts(language, own))

  private def texts(language: String, of: Map[String, String]): Map[String, MessageText] =
    val plurals = PluralForms(language)
    of.map((key, text) => key -> MessageText.of(text, plurals))

  /** The texts of a file as they stand in it, by their keys. */
  private[bots] def read(anchor: Class[?], language: String): Map[String, String] =
    val file = s"$language.json"
    val stream = Option(anchor.getResourceAsStream(s"i18n/$file"))
      .getOrElse(throw MessagesNotRead(file, None))
    try
      val json = Using.resource(stream)(in => String(in.readAllBytes, UTF_8))
      ujson.read(json).obj.toMap.removed(Metadata).map((key, text) => key -> text.str)
    catch case NonFatal(e) => throw MessagesNotRead(file, Some(e))
