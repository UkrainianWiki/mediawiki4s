package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale

import scala.util.Try
import scala.util.matching.Regex

/** The title that a site gives a document in the file name of its export. */
private[metrics] object DocumentTitle:

  /** A name and its value, which is in quotation marks or ends at a `;`. */
  private val Parameter = """;\s*+([A-Za-z*]++)\s*+=\s*+("(?:[^"\\]++|\\.)*+"|[^;"]*+)""".r
  private val Encoded = "(?i:UTF-8)'[^']*'(.+)".r
  private val Escape = """\\(.)""".r
  private val Hidden = """[\p{Cf}\p{Co}\p{Cn}\p{Cs}]""".r
  private val FileType = """(?i)\.xlsx$""".r

  /** In place of bytes that are no text. */
  private val NoText = '\ufffd'

  /** The file name of a `Content-Disposition`, without `.xlsx`: that of `filename*`, or where there
    * is none that reads, of `filename`. It is one line without hidden characters, a long one cut.
    */
  def of(disposition: String): Option[String] =
    val all = Parameter
      .findAllMatchIn(disposition)
      .map(_.subgroups)
      .collect { case List(name, value) => name.toLowerCase(Locale.ROOT) -> value.trim }
      .toVector
    def named(name: String) = all.collectFirst { case (`name`, value) => value }
    named("filename*")
      .flatMap(decoded)
      .flatMap(shown)
      .orElse(named("filename").map(plain).flatMap(shown))

  private def decoded(value: String): Option[String] = value match
    case Encoded(text) =>
      Try(URLDecoder.decode(text.replace("+", "%2B"), UTF_8)).toOption.filterNot(_.contains(NoText))
    case _ => None

  private def plain(value: String): String =
    if value.startsWith("\"") then
      Escape.replaceAllIn(
        value.stripPrefix("\"").stripSuffix("\""),
        found => Regex.quoteReplacement(found.group(1))
      )
    else value

  private def shown(name: String): Option[String] =
    val line = PublishedText.line(Hidden.replaceAllIn(name, ""))
    Some(PublishedText.shortLine(FileType.replaceFirstIn(line, ""))).filter(_.nonEmpty)
