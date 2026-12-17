package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** The aliases of wikis: a file of `alias = endpoint` lines, which names wikis and never holds a
  * secret.
  */
private[mediawiki4s] object Aliases:

  private val ConfigVariable = "XDG_CONFIG_HOME"
  private val ConfigFolder = ".config"
  private val ToolFolder = "mwx"
  private val FileName = "wikis"
  private val Comment = "#"
  private val Separator = '='
  private val UserInfoEnd = '@'
  private val SchemeEnd = "://"
  private val PathStart = '/'

  /** Words that mark a line as holding a secret, in any case. */
  private val Secretive = Vector("password", "token", "secret")

  /** The aliases of `text`: one `alias = endpoint` per line, blank lines and lines starting with
    * `#` skipped. A line whose value names a user (`user:pass@host`) or whose text holds
    * `password`, `token` or `secret` (any case) is refused, the message naming the line's number
    * only; so is a line without `=` and an alias given twice.
    */
  def read(text: String): Either[UsageError, Map[String, String]] =
    text.linesIterator.zipWithIndex.foldLeft[Either[UsageError, Map[String, String]]](
      Right(Map.empty)
    ) { case (sofar, (line, index)) =>
      val number = index + 1
      sofar.flatMap { aliases =>
        val content = line.strip
        if content.isEmpty || content.startsWith(Comment) then Right(aliases)
        else if Secretive.exists(content.toLowerCase(Locale.ROOT).contains) then
          Left(refused(number, "an alias names an endpoint, never a secret"))
        else
          content.indexOf(Separator) match
            case -1 => Left(refused(number, "write alias = endpoint"))
            case at =>
              val name = content.substring(0, at).strip
              val endpoint = content.substring(at + 1).strip
              if name.isEmpty || endpoint.isEmpty then
                Left(refused(number, "write alias = endpoint"))
              else if userInfo(endpoint) then
                Left(refused(number, "an endpoint holds no user name or password"))
              else if aliases.contains(name) then
                Left(refused(number, s"the alias $name is given twice"))
              else Right(aliases + (name -> endpoint))
      }
    }

  /** The aliases of `$XDG_CONFIG_HOME/mwx/wikis`, else of `{home}/.config/mwx/wikis`; none when the
    * file does not exist.
    */
  def load(env: Map[String, String], home: Path): Either[UsageError, Map[String, String]] =
    load(env, Some(home))

  /** [[load]] with the home folder unknown: only `$XDG_CONFIG_HOME` is read then. */
  def load(env: Map[String, String], home: Option[Path]): Either[UsageError, Map[String, String]] =
    val config = env
      .get(ConfigVariable)
      .filter(_.nonEmpty)
      .map(Path.of(_))
      .orElse(home.map(_.resolve(ConfigFolder)))
    config.map(_.resolve(ToolFolder).resolve(FileName)).filter(Files.exists(_)) match
      case None       => Right(Map.empty)
      case Some(file) =>
        Try(Files.readString(file, StandardCharsets.UTF_8)).toEither.left
          .map(e => UsageError(s"cannot read the aliases file $file: ${e.getClass.getSimpleName}"))
          .flatMap(read)

  private def refused(number: Int, problem: String): UsageError =
    UsageError(s"aliases file line $number: $problem")

  /** Whether the address's authority holds a user (`user@host`, `user:pass@host`). */
  private def userInfo(endpoint: String): Boolean =
    val afterScheme = endpoint.indexOf(SchemeEnd) match
      case -1 => endpoint
      case at => endpoint.substring(at + SchemeEnd.length)
    afterScheme.takeWhile(_ != PathStart).contains(UserInfoEnd)
