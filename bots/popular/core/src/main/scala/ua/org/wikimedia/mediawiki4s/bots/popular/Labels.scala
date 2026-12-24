package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.charset.StandardCharsets.UTF_8

/** The column headers of the wikitable, in the wiki's language where the bot has them. */
final case class Labels(rank: String, article: String, readers: String, all: String)

object Labels:
  /** A line holds a key and a text. */
  private val KeyAndText = 2

  val English: Labels = Labels("#", "Article", "Readers' views", "All views, bots included")

  /** The labels of the wiki's language (`labels/{language}.tsv` in the bot's resources, the
    * language being the first part of the wiki's name), English for what they lack.
    */
  def forWiki(wiki: String): Labels =
    val language = wiki.takeWhile(_ != '.')
    val texts = Option(getClass.getResourceAsStream(s"labels/$language.tsv")).fold(Map.empty) {
      in =>
        try read(String(in.readAllBytes, UTF_8).linesIterator.toVector)
        finally in.close()
    }
    Labels(
      texts.getOrElse("rank", English.rank),
      texts.getOrElse("article", English.article),
      texts.getOrElse("readers", English.readers),
      texts.getOrElse("all", English.all)
    )

  /** Lines of a key, a tab and the text; blank lines and lines that start with `#` are skipped. */
  def read(lines: Seq[String]): Map[String, String] =
    lines
      .filterNot(line => line.isBlank || line.startsWith("#"))
      .flatMap(line =>
        line.split("\t", KeyAndText) match
          case Array(key, text) => Some(key.trim -> text.trim)
          case _                => None
      )
      .toMap
