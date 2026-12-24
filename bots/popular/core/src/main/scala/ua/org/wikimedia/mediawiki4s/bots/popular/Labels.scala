package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.bots.{MessageKey, Messages}

/** A text of the list, its page or its cards, by its key in the files of texts, and how many values
  * it takes.
  */
enum Label(val key: String, val params: Int) extends MessageKey:
  case RankColumn extends Label("popular-column-rank", 0)
  case ArticleColumn extends Label("popular-column-article", 0)
  case ReadersColumn extends Label("popular-column-readers", 0)
  case AllColumn extends Label("popular-column-all", 0)
  case CardTitle extends Label("popular-card-title", 1)
  case WikipediaCardTitle extends Label("popular-card-title-wikipedia", 1)
  case CardFooter extends Label("popular-card-footer", 2)
  case Summary extends Label("popular-publish-summary", 2)
  case CardDescription extends Label("popular-card-description", 3)
  case CardFilePrefix extends Label("popular-card-file-prefix", 1)

/** The column headers of the wikitable, in the wiki's language where the bot has them. */
final case class Labels(rank: String, article: String, readers: String, all: String)

object Labels:

  /** The languages that have a file, `i18n/{language}.json` in the bot's resources. */
  val Languages: Vector[String] = Vector(Messages.English, "uk")

  val English: Labels = of(load(Messages.English))

  /** The labels of the wiki's language, English for what the bot lacks in it. */
  def forWiki(wiki: String): Labels = of(texts(wiki))

  /** The bot's texts in the wiki's language, the first part of the wiki's name; English for a
    * language without a file and for a text that a file lacks.
    */
  def texts(wiki: String): Messages =
    val language = wiki.takeWhile(_ != '.')
    load(if Languages.contains(language) then language else Messages.English)

  private def load(language: String): Messages = Messages.load(classOf[Label], language)

  private def of(texts: Messages): Labels =
    Labels(
      texts(Label.RankColumn),
      texts(Label.ArticleColumn),
      texts(Label.ReadersColumn),
      texts(Label.AllColumn)
    )
